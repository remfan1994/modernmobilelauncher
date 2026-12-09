package vip.thatiam.mml3;

import android.app.Notification;
import android.content.Context;
import android.net.Uri;
import android.service.notification.StatusBarNotification;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.lang.reflect.Field;
import java.util.Comparator;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

/** Archive discovery and literal call text regression cases. */
public final class IntegrityRegressionTest {
    private static int checks, failures;
    private static void check(boolean ok, String why) {
        checks++;
        if (!ok) { failures++; System.out.println("FAIL: " + why); }
    }
    private static String folder(Path p) { return Uri.forPath("/tree/" + p.toAbsolutePath()).toString(); }
    private static String name(int year, int i) {
        return Retention.fileName("MML3-session-" + year + "-01-01_00-00-00.000Z", i);
    }
    private static void archive(Path dir) throws Exception {
        Context c = new Context(); LogStore store = new LogStore(c);
        Retention.Limits l = new Retention.Limits(64,64,0);
        String f = folder(dir), older = name(2020,1), newer = name(2021,1), bad = name(2022,1);
        byte[] line = LogRecord.now(LogRecord.NOTIFICATION,"app","saved","body").bytes();
        Files.write(dir.resolve(older),line);
        store.applyLimits(f,l); store.refreshPreviousFile();
        check(store.page(false).previousFile.equals(older), "first historical reference discovered");
        Files.write(dir.resolve(newer),line);
        store.refreshPreviousFile();
        check(store.page(false).previousFile.equals(newer), "Home discovers newly added newer historical file");
        Files.write(dir.resolve(bad),"not a saved log record\n".getBytes(StandardCharsets.UTF_8));
        LogStore restart = new LogStore(c); restart.applyLimits(f,l); restart.refreshPreviousFile();
        check(restart.page(false).previousFile.equals(newer), "newline alone does not qualify as a saved log record");
        Files.delete(dir.resolve(newer)); Files.delete(dir.resolve(older));
        restart.refreshPreviousFile();
        check(restart.page(false).previousFile.isEmpty(), "no saved reference when only malformed text exists");
        Files.write(dir.resolve(older),line);
        Files.write(dir.resolve(older),"torn tail".getBytes(StandardCharsets.UTF_8),java.nio.file.StandardOpenOption.APPEND);
        restart.refreshPreviousFile();
        check(restart.page(false).previousFile.equals(older), "valid record with torn tail is still a valid archive");
        check(Files.readAllLines(dir.resolve(bad)).get(0).equals("not a saved log record"), "malformed file not rewritten");
        store.append(f,l,LogRecord.now(LogRecord.NOTIFICATION,"app","new live","")); store.flush();
        String saved = store.page(false).previousFile;
        Files.write(dir.resolve(name(9999,1)),line);
        store.refreshPreviousFile();
        check(store.page(false).previousFile.equals(saved), "actual current-process saved file retains precedence over future filename");
        c.getContentResolver().failList = true; store.refreshPreviousFile();
        check(store.page(false).archiveFooter.contains("unavailable"), "inspection error is not mistaken for missing archive");
        c.getContentResolver().failList = false; store.refreshPreviousFile();
        check(store.page(false).previousFile.equals(saved), "current saved reference recovers after failed inspection");
        check(android.os.ParcelFileDescriptor.openCount()==0 && android.database.Cursor.openCount()==0,"storage handles closed");
    }
    private static void post(NotificationCapture capture,String key,String body) {
        Notification n = new Notification(); n.category=Notification.CATEGORY_CALL;
        n.extras.putCharSequence(Notification.EXTRA_TITLE,"Call in progress");
        n.extras.putCharSequence(Notification.EXTRA_TEXT,body);
        capture.onNotificationPosted(new StatusBarNotification("dialer",key,1L,n));
    }
    private static void calls(Path dir) throws Exception {
        NotificationCapture capture = new NotificationCapture(); Logger logger = Logger.get(capture);
        Field f=Logger.class.getDeclaredField("worker"); f.setAccessible(true);
        ThreadPoolExecutor worker=(ThreadPoolExecutor)f.get(logger);
        try {
            logger.prefs.edit().putString("folder",folder(dir)).apply(); capture.onListenerConnected();
            post(capture,"room","RoomA12:34B 0:00");
            post(capture,"room","RoomA12:35B 0:01");
            post(capture,"room","RoomA12:35B 0:02");
            post(capture,"slot","slot_1:20 0:00");
            post(capture,"slot","slot_1:21 0:01");
            post(capture,"slot","slot_1:21 0:02");
            post(capture,"paren","Alice (0:00)");
            post(capture,"paren","Alice (0:01)");
            post(capture,"paren","Bob (0:02)");
            CountDownLatch done=new CountDownLatch(1); AtomicReference<LogStore.Page> result=new AtomicReference<>();
            logger.page(false,(page,error)->{ if(error==null) result.set(page); done.countDown(); });
            if(!done.await(5,TimeUnit.SECONDS)||result.get()==null) throw new AssertionError("page unavailable");
            java.util.List<String> bodies=result.get().rows.stream().map(r->r.record.body).collect(Collectors.toList());
            check(bodies.contains("RoomA12:34B 0:00") && bodies.contains("RoomA12:35B 0:01"),"embedded alphanumeric identifier change captured");
            check(!bodies.contains("RoomA12:35B 0:02"),"standalone timer still deduplicated");
            check(bodies.contains("slot_1:20 0:00") && bodies.contains("slot_1:21 0:01"),"underscore-delimited identifier change captured");
            check(!bodies.contains("slot_1:21 0:02"),"ordinary timer tick still suppressed");
            check(bodies.contains("Alice (0:00)") && !bodies.contains("Alice (0:01)") && bodies.contains("Bob (0:02)"),"parenthesized timer and genuine caller change");
        } finally { capture.onDestroy(); worker.shutdown(); worker.awaitTermination(5,TimeUnit.SECONDS); }
    }
    public static void main(String[] args) throws Exception {
        Path root=Files.createTempDirectory("mml-integrity-regression");
        try {
            archive(Files.createDirectory(root.resolve("archive")));
            calls(Files.createDirectory(root.resolve("calls")));
            if(failures!=0) throw new AssertionError(failures+" failures in "+checks+" checks");
            System.out.println("PASS: archive discovery and literal call text: "+checks+" checks.");
        } finally {
            try(java.util.stream.Stream<Path> p=Files.walk(root)) {
                for(Path file:p.sorted(Comparator.reverseOrder()).collect(Collectors.toList())) Files.deleteIfExists(file);
            }
        }
    }
}
