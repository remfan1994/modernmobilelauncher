package vip.thatiam.mml3;

import android.content.Context;
import android.content.ContentResolver;
import android.net.Uri;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

/** The actual worker and store, with local-file SAF and preference doubles. */
public final class ConfigurationRecoveryTest {
    private static int checks, failures;
    private static boolean baseline;
    private static final String OLD = Retention.sessionName(java.time.Instant.parse("2020-01-01T00:00:00Z"));
    private static void check(boolean ok, String name) {
        checks++;
        if (!ok) {
            failures++;
            if (!baseline) throw new AssertionError(name);
            System.out.println("  BASELINE FAIL: " + name);
        }
    }
    private static String folder(Path path) { return Uri.forPath("/tree/" + path.toAbsolutePath()).toString(); }
    private static void configure(Logger l, Path path, int total) {
        l.prefs.edit().putString("folder", folder(path)).putInt("memory_kib", 64)
                .putInt("file_kib", 64).putInt("total_mib", total).apply();
    }
    private static String invoke(java.util.function.Consumer<Logger.AppendCallback> call) throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> result = new AtomicReference<>("missing callback");
        call.accept(error -> { result.set(error); done.countDown(); });
        if (!done.await(10, TimeUnit.SECONDS)) throw new AssertionError("callback timed out");
        return result.get();
    }
    private static void drain(ThreadPoolExecutor worker) throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        worker.execute(done::countDown);
        if (!done.await(10, TimeUnit.SECONDS)) throw new AssertionError("drain timed out");
    }
    private static void rejectApply(Logger l, ThreadPoolExecutor worker, Path path, int total) throws Exception {
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        worker.execute(() -> {
            entered.countDown();
            try { release.await(10, TimeUnit.SECONDS); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        });
        try {
            if (!entered.await(5, TimeUnit.SECONDS)) throw new AssertionError("block timed out");
            for (int i = 0; i < 512; i++) worker.execute(() -> {});
            configure(l, path, total);
            check(invoke(l::applyLimits) != null, "saturated worker rejects settings application");
            check(l.error().contains("not yet applied"), "rejected settings application retains last distinct diagnostic");
        } finally { release.countDown(); }
        // The worker must have removed at least one item before the barrier is submitted.
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (worker.getQueue().remainingCapacity() == 0 && System.nanoTime() < deadline) Thread.yield();
        drain(worker);
    }
    private static long size(Path p) throws Exception {
        long total = 0;
        try (java.util.stream.Stream<Path> paths = Files.list(p)) {
            for (Path f : paths.filter(x -> Retention.managed(x.getFileName().toString())).collect(Collectors.toList())) total += Files.size(f);
        }
        return total;
    }
    private static boolean hasRecord(Path p, String title) throws Exception {
        try (java.util.stream.Stream<Path> paths = Files.list(p)) {
            for (Path f : paths.filter(x -> Retention.managed(x.getFileName().toString())).collect(Collectors.toList())) {
                for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                    LogRecord r = LogRecord.parse(line);
                    if (r != null && title.equals(r.title)) return true;
                }
            }
        }
        return false;
    }
    private static void switchStress(Logger l, ThreadPoolExecutor worker, ContentResolver io, Path root) throws Exception {
        Path a = Files.createDirectory(root.resolve("stress-a")), b = Files.createDirectory(root.resolve("stress-b"));
        byte[] unrelated = {17, 23, 42};
        Files.write(a.resolve("keep.txt"), unrelated); Files.write(b.resolve("keep.txt"), unrelated);
        configure(l, a, 1); check(invoke(l::applyLimits) == null, "initial stress folder applied");
        char[] chars = new char[600]; java.util.Arrays.fill(chars, 'x'); String body = new String(chars);
        int switches = 100, input = 0; long maximum = 0;
        for (int i = 0; i < switches; i++) {
            Path current = i % 2 == 0 ? a : b, next = current.equals(a) ? b : a;
            String prefix = current.equals(a) ? "switch-A-" : "switch-B-";
            for (int n = 0; n < 80; n++) {
                LogRecord record = LogRecord.now(LogRecord.NOTIFICATION, "example.app", prefix + input++, body);
                check(invoke(cb -> l.append(record, cb)) == null, "stress input admitted");
            }
            if (i % 10 == 0) {
                rejectApply(l, worker, next, 1);
                long nextBefore = size(next);
                io.failList = true;
                try { check(invoke(l::save) != null, "failed switch save reported"); }
                finally { io.failList = false; }
                check(size(next) == nextBefore, "failed switch leaves destination untouched");
                check(invoke(l::save) == null, "failed switch recovered");
            } else {
                configure(l, next, 1);
                check(invoke(l::applyLimits) == null, "stress switch applied");
                check(invoke(l::save) == null, "stress save succeeded");
            }
            maximum = Math.max(maximum, Math.max(size(a), size(b)));
            check(maximum <= 1048576, "archive cap maintained in both folders at successful checkpoints");
            check(android.os.ParcelFileDescriptor.openCount() == 0 && android.database.Cursor.openCount() == 0,
                    "no open host descriptor or cursor after switch");
        }
        int retained = 0;
        for (Path directory : new Path[]{a, b}) {
            String prefix = directory.equals(a) ? "switch-A-" : "switch-B-";
            try (java.util.stream.Stream<Path> paths = Files.list(directory)) {
                for (Path file : paths.filter(p -> Retention.managed(p.getFileName().toString())).collect(Collectors.toList())) {
                    for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                        LogRecord record = LogRecord.parse(line);
                        check(record != null && record.title.startsWith(prefix), "retained record in correct directory");
                        retained++;
                    }
                }
            }
            check(java.util.Arrays.equals(Files.readAllBytes(directory.resolve("keep.txt")), unrelated), "unrelated file preserved");
        }
        check(retained > 0 && retained < input, "retention occurred in stress run");
        System.out.println("  Configuration endurance: " + switches + " folder switches, " + input + " events, 10 injected failed switches, " + retained + " retained records, max " + maximum + "/1048576 bytes per folder at successful checkpoints.");
    }
    public static void main(String[] args) throws Exception {
        baseline = args.length > 0 && args[0].equals("baseline");
        Path root = Files.createTempDirectory("mml-settings-recovery");
        Context c = new Context(); ContentResolver io = c.getContentResolver(); Logger l = Logger.get(c);
        Field f = Logger.class.getDeclaredField("worker"); f.setAccessible(true);
        ThreadPoolExecutor worker = (ThreadPoolExecutor)f.get(l);
        try {
            Path a = Files.createDirectory(root.resolve("a")), b = Files.createDirectory(root.resolve("b"));
            configure(l, a, 0);
            l.startSession(); drain(worker);
            check(invoke(l::save) == null, "initial session save succeeds");
            Path large = a.resolve(Retention.fileName(OLD, 1));
            Files.write(large, new byte[1048577]);
            rejectApply(l, worker, a, 1);
            check(invoke(l::save) == null, "manual save accepts latest settings after rejected application");
            check(size(a) <= 1048576, "manual save enforces new cap even with empty pending buffer");
            int listings = io.listings;
            check(invoke(l::save) == null && io.listings == listings, "unchanged empty save performs no storage scan");

            // A notification can observe a new policy even though Apply was rejected.
            // Deleting that last live notification must not erase the pending trim.
            configure(l, a, 0); check(invoke(l::applyLimits) == null, "unlimited policy applied");
            if (Files.exists(large)) Files.delete(large);
            Files.write(large, new byte[1048577]);
            rejectApply(l, worker, a, 1);
            check(invoke(cb -> l.append(LogRecord.now(LogRecord.NOTIFICATION,"example.app","temporary",""), cb)) == null, "new input accepted under latest policy");
            AtomicReference<LogStore.Row> row = new AtomicReference<>();
            CountDownLatch ready = new CountDownLatch(1);
            l.page(false, (page,error) -> { if (error == null) row.set(page.rows.get(0)); ready.countDown(); });
            check(ready.await(5, TimeUnit.SECONDS) && row.get()!=null, "new row visible");
            check(invoke(cb -> l.deleteEntry(row.get(), cb)) == null, "last live row deleted");
            check(invoke(l::save) == null && size(a) <= 1048576, "policy change remains retryable after last live row deleted");

            // Folder changes must flush the old directory using its old policy first.
            configure(l, a, 0); check(invoke(l::applyLimits) == null, "old unlimited policy restored");
            check(invoke(cb -> l.append(LogRecord.now(LogRecord.NOTIFICATION,"example.app","old pending",""), cb)) == null, "old-folder record accepted");
            Files.write(b.resolve(Retention.fileName(OLD, 1)), new byte[1048577]);
            rejectApply(l, worker, b, 1);
            io.failFileQuery = true; io.failList = true;
            check(invoke(l::save) != null, "failed old-directory save reports failure");
            check(size(b) == 1048577, "failed old-directory save leaves new directory untouched");
            io.failFileQuery = false; io.failList = false;
            check(invoke(l::save) == null, "retry succeeds after provider recovery");
            check(size(b) <= 1048576, "manual save applies new folder retention after old batch saved");
            check(hasRecord(a, "old pending") && !hasRecord(b,"old pending"), "old pending record saved only to original directory");
            check(invoke(cb -> l.append(LogRecord.now(LogRecord.NOTIFICATION,"example.app","new pending",""), cb)) == null, "new-folder record accepted");
            check(invoke(l::save) == null && hasRecord(b,"new pending") && !hasRecord(a,"new pending"), "new record saved only to new directory");
            // An invalid preference must not prevent saving an earlier valid batch.
            check(invoke(cb -> l.append(LogRecord.now(LogRecord.NOTIFICATION,"example.app","before invalid folder",""), cb)) == null, "record admitted before invalid folder preference");
            l.prefs.edit().putString("folder", "content://wrong.provider/tree/bad").apply();
            check(invoke(l::save) != null, "invalid requested folder reported by save");
            check(hasRecord(b,"before invalid folder"), "old batch saved despite invalid new folder");
            configure(l, b, 1);
            check(invoke(l::save) == null, "restored valid preference permits normal save");
            if (!baseline) switchStress(l, worker, io, root);
            // A rejected policy change must also be respected by a shutdown save.
            configure(l, b, 0); check(invoke(l::applyLimits) == null, "unlimited policy before shutdown");
            Files.write(b.resolve(Retention.fileName(OLD, 1)), new byte[1048577]);
            rejectApply(l, worker, b, 1);
            check(c.shutdown().await(), "shutdown save completed");
            check(size(b) <= 1048576, "shutdown respects latest persisted limit after rejected apply");
            if (baseline) System.out.println("BASELINE: " + failures + " failures in " + checks + " checks.");
            else System.out.println("PASS: configuration recovery, rejected apply, folder isolation and shutdown: " + checks + " assertions.");
        } finally {
            worker.shutdown(); worker.awaitTermination(10, TimeUnit.SECONDS);
            try (java.util.stream.Stream<Path> paths = Files.walk(root)) {
                for (Path p : paths.sorted(Comparator.reverseOrder()).collect(Collectors.toList())) Files.deleteIfExists(p);
            }
        }
    }
}
