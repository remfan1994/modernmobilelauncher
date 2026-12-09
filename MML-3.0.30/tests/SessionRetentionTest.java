package vip.thatiam.mml3;

import android.app.Notification;
import android.content.Intent;
import android.net.Uri;
import android.service.notification.StatusBarNotification;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

/** Regression: lock/unlock must not empty the live log when the limit is crossed. */
public final class SessionRetentionTest {
    private static int checks;
    private static void check(boolean ok, String label) {
        checks++; if (!ok) throw new AssertionError(label);
    }
    private static LogStore.Page page(Logger logger, boolean notifications) throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<LogStore.Page> result = new AtomicReference<>();
        logger.page(notifications, (p,e) -> { result.set(p); done.countDown(); });
        check(done.await(5, TimeUnit.SECONDS) && result.get() != null, "page returned");
        return result.get();
    }
    private static List<String> archive(Path directory) throws Exception {
        List<String> rows = new ArrayList<>();
        try (java.util.stream.Stream<Path> files = Files.list(directory)) {
            for (Path p : files.filter(f -> Retention.managed(f.getFileName().toString())).sorted().collect(Collectors.toList()))
                rows.addAll(Files.readAllLines(p, StandardCharsets.UTF_8));
        }
        return rows;
    }
    private static String line(LogStore.Row row) {
        String s = new String(row.record.bytes(), StandardCharsets.UTF_8);
        return s.substring(0, s.length() - 1);
    }
    private static StatusBarNotification post(NotificationCapture capture, String name, long id) {
        Notification notification = new Notification();
        notification.extras.putCharSequence(Notification.EXTRA_TITLE, name);
        notification.extras.putCharSequence(Notification.EXTRA_TEXT, "Retained notification text");
        StatusBarNotification sbn = new StatusBarNotification("example.app", name, id, notification);
        capture.onNotificationPosted(sbn);
        return sbn;
    }
    private static LogRecord filler(int index, int length) {
        char[] text = new char[length]; Arrays.fill(text, 'x');
        return new LogRecord("2026-11-27T10:00:00-08:00", LogRecord.NOTIFICATION, "example.app", "fill " + index, new String(text));
    }
    private static void event(NotificationCapture capture, String action) {
        capture.systemEvent(action);
    }
    public static void main(String[] args) throws Exception {
        Path directory = Files.createTempDirectory("mml-lock-retention");
        NotificationCapture capture = new NotificationCapture();
        Logger logger = Logger.get(capture);
        Field field = Logger.class.getDeclaredField("worker"); field.setAccessible(true);
        ThreadPoolExecutor worker = (ThreadPoolExecutor)field.get(logger);
        try {
            logger.prefs.edit().putString("folder", Uri.forPath("/tree/" + directory.toAbsolutePath()).toString())
                    .putInt("memory_kib", 64).putInt("total_mib", 0).apply();
            capture.onListenerConnected();
            StatusBarNotification first = post(capture, "first", 1);
            post(capture, "second", 2); post(capture, "third", 3);
            List<LogStore.Row> original = page(logger, true).rows;
            check(original.size() == 4, "three notifications and one session marker");
            event(capture, Intent.ACTION_SCREEN_OFF);
            capture.onNotificationRemoved(first);
            capture.onListenerDisconnected(); capture.onListenerConnected();
            event(capture, Intent.ACTION_SCREEN_ON); event(capture, Intent.ACTION_USER_PRESENT);
            check(page(logger, true).rows.equals(original), "dismissal, lock and reconnect preserve all existing notification rows below limit");
            check(archive(directory).isEmpty(), "no disk writes below RAM limit");
            // Fill the RAM buffer exactly, without any archive I/O.
            final long limit = 64 * 1024L;
            List<LogStore.Row> full = page(logger, false).rows;
            long memory = full.stream().mapToLong(r -> r.memory).sum();
            int i = 0;
            while (true) {
                LogRecord candidate = filler(i, 8192);
                long cost = LogStore.memoryCost(candidate);
                if (memory + cost > limit) break;
                logger.append(candidate); memory += cost; i++;
            }
            long available = limit - memory;
            long base = LogStore.memoryCost(filler(i, 0));
            if (available >= base) {
                LogRecord last = filler(i, (int)Math.min(8192, (available - base)/2));
                logger.append(last); memory += LogStore.memoryCost(last);
            }
            List<LogStore.Row> expected = new ArrayList<>(page(logger, false).rows);
            Collections.reverse(expected);
            List<String> expectedArchive = new ArrayList<>();
            check(archive(directory).isEmpty(), "filled live buffer without premature archive");
            check(memory == expected.stream().mapToLong(r -> r.memory).sum(), "known memory charge");
            for (String action : new String[]{Intent.ACTION_SCREEN_OFF, Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT}) {
                event(capture, action);
                List<LogStore.Row> after = page(logger, false).rows;
                LogStore.Row newest = after.get(0);
                check(LogRecord.DEVICE.equals(newest.record.kind), "device event admitted");
                while (memory + newest.memory > limit) {
                    LogStore.Row expired = expected.remove(0);
                    memory -= expired.memory; expectedArchive.add(line(expired));
                }
                expected.add(newest); memory += newest.memory;
                List<LogStore.Row> newestFirst = new ArrayList<>(expected); Collections.reverse(newestFirst);
                check(after.equals(newestFirst), "only minimum oldest prefix archived on " + action);
                check(archive(directory).equals(expectedArchive), "archived exactly expired rows in order");
                check(page(logger, true).rows.equals(newestFirst.stream().filter(r -> r.record.visibleIn(true)).collect(Collectors.toList())), "notification view is a filter, not a separate log");
            }
            check(!expectedArchive.isEmpty(), "test actually crossed RAM limit");
            check(page(logger, true).rows.size() >= 2, "recent notifications still visible after unlock");
            check(capture.shutdown().await(), "shutdown finished");
            for (LogStore.Row row : expected) expectedArchive.add(line(row));
            check(archive(directory).equals(expectedArchive), "shutdown saved every remaining admitted row once");
            System.out.println("PASS: lock/unlock, notification dismissal, reconnect, exact FIFO overflow and shutdown: " + checks + " assertions (host doubles).");
        } finally {
            capture.onDestroy(); worker.shutdown(); worker.awaitTermination(5, TimeUnit.SECONDS);
            try (java.util.stream.Stream<Path> paths = Files.walk(directory)) {
                for (Path p : paths.sorted(Comparator.reverseOrder()).collect(Collectors.toList())) Files.deleteIfExists(p);
            }
        }
    }
}
