package vip.thatiam.mml3;

import android.content.Context;
import android.net.Uri;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

/** A process timestamp can collide with an earlier session after a clock reset. */
public final class SegmentOrderingTest {
    private static int checks, failures;
    private static void check(boolean ok, String why) {
        checks++;
        if (!ok) { failures++; System.out.println("FAIL: " + why); }
    }
    private static String folder(Path dir) {
        return Uri.forPath("/tree/" + dir.toAbsolutePath()).toString();
    }
    private static String session(LogStore store) throws Exception {
        Field f = LogStore.class.getDeclaredField("session"); f.setAccessible(true);
        return (String) f.get(store);
    }
    private static LogRecord row(String title, int size) {
        char[] chars = new char[size]; Arrays.fill(chars, 'x');
        return LogRecord.now(LogRecord.NOTIFICATION, "example.app", title, new String(chars));
    }
    private static List<Path> files(Path dir) throws Exception {
        try (java.util.stream.Stream<Path> s = Files.list(dir)) {
            return s.filter(p -> Retention.managed(p.getFileName().toString())).sorted().collect(Collectors.toList());
        }
    }
    private static void collision(Path dir) throws Exception {
        Context c = new Context(); LogStore store = new LogStore(c);
        String prefix = session(store), f = folder(dir);
        Retention.Limits limits = new Retention.Limits(256, 64, 0);
        byte[] original = row("historical", 12).bytes();
        Path old = dir.resolve(Retention.fileName(prefix, 9));
        Files.write(old, original);
        // Missing 1..8 represent earlier expired or moved segments.
        store.append(f, limits, row("new", 12)); store.flush();
        String name = store.page(false).previousFile;
        check(name.equals(Retention.fileName(prefix, 10)), "new save follows highest surviving segment, not first gap");
        check(Arrays.equals(Files.readAllBytes(old), original), "old segment not adopted or rewritten");
        check(files(dir).size() == 2, "exactly one new segment created");
        LogStore reopened = new LogStore(c);
        reopened.applyLimits(f, limits); reopened.refreshPreviousFile();
        check(reopened.page(false).previousFile.equals(name), "new process discovers the actual newest saved segment");
        // A subsequent rotation also skips a newly encountered high segment.
        Path higher = dir.resolve(Retention.fileName(prefix, 25));
        Files.write(higher, original);
        for (int i = 0; i < 10; i++) store.append(f, limits, row("rotate " + i, 8192));
        store.flush();
        check(store.page(false).previousFile.equals(Retention.fileName(prefix, 26)), "rotation advances past newly encountered higher segment");
        check(Arrays.equals(Files.readAllBytes(higher), original), "higher preexisting file preserved");
        check(store.pendingBytes() == 0, "all new rows saved");
    }
    private static void retention(Path dir) throws Exception {
        Context c = new Context(); LogStore store = new LogStore(c);
        String prefix = session(store), f = folder(dir);
        Retention.Limits limits = new Retention.Limits(256, 64, 1);
        Path old = dir.resolve(Retention.fileName(prefix, 9));
        byte[] oldRow = row("historical", 8192).bytes();
        try (java.io.OutputStream out = Files.newOutputStream(old)) {
            for (int i = 0; i < 120; i++) out.write(oldRow);
        }
        check(Files.size(old) < limits.totalBytes(), "fixture initially within total cap");
        for (int i = 0; i < 5; i++) store.append(f, limits, row("event " + i, 8192));
        store.flush();
        check(Files.exists(old), "older file remains until retention actually needs to expire it");
        for (int i = 5; i < 10; i++) store.append(f, limits, row("event " + i, 8192));
        store.flush();
        check(!Files.exists(old), "older high-numbered file expires before newly saved low-numbered rows");
        int count = 0; long bytes = 0; boolean ordered = true;
        for (Path path : files(dir)) {
            bytes += Files.size(path);
            for (String line : Files.readAllLines(path, java.nio.charset.StandardCharsets.UTF_8)) {
                LogRecord r = LogRecord.parse(line);
                if (r == null || !r.title.startsWith("event ")) continue;
                ordered &= r.title.equals("event " + count); count++;
            }
        }
        check(count == 10, "retention preserves all ten recent events");
        check(ordered, "recent records remain in exact chronological order");
        check(bytes <= limits.totalBytes(), "total limit still enforced");
        check(store.pendingBytes() == 0, "all recent records removed from RAM only after writes");
        check(android.os.ParcelFileDescriptor.openCount() == 0 && android.database.Cursor.openCount() == 0, "no storage handle leaks");
    }
    private static void folders(Path root) throws Exception {
        Path a = Files.createDirectory(root.resolve("a")), b = Files.createDirectory(root.resolve("b"));
        LogStore store = new LogStore(new Context());
        String prefix = session(store);
        Retention.Limits limits = new Retention.Limits(64, 64, 0);
        Files.write(a.resolve(Retention.fileName(prefix, 7)), row("old A", 12).bytes());
        Files.write(b.resolve(Retention.fileName(prefix, 20)), row("old B", 12).bytes());
        store.append(folder(a), limits, row("new A", 12)); store.flush();
        check(store.page(false).previousFile.equals(Retention.fileName(prefix, 8)), "first folder follows existing sequence");
        store.append(folder(b), limits, row("new B", 12)); store.flush();
        check(store.page(false).previousFile.equals(Retention.fileName(prefix, 21)), "second folder follows existing sequence");
        store.append(folder(a), limits, row("return A", 12)); store.flush();
        check(store.page(false).previousFile.equals(Retention.fileName(prefix, 22)), "return to first folder does not rewind sequence");
    }
    private static void exhaustion(Path dir) throws Exception {
        LogStore store = new LogStore(new Context());
        String prefix = session(store), f = folder(dir);
        Retention.Limits limits = new Retention.Limits(64, 64, 0);
        Path max = dir.resolve(Retention.fileName(prefix, 99999999L));
        byte[] previous = row("maximum", 12).bytes();
        Files.write(max, previous);
        store.append(f, limits, row("pending", 12));
        long pending = store.pendingBytes();
        boolean failed = false;
        try { store.flush(); } catch (Exception expected) { failed = true; }
        check(failed, "exhausted name range fails safely instead of reusing a lower segment");
        check(store.pendingBytes() == pending && store.page(false).rows.size() == 1, "exhausted range preserves pending record");
        check(files(dir).size() == 1 && Arrays.equals(Files.readAllBytes(max), previous), "exhausted range leaves existing file unchanged and creates nothing");
        Files.delete(max); store.flush();
        check(store.pendingBytes() == 0, "removing external maximum allows retry without restarting logger");
        check(store.page(false).previousFile.equals(Retention.fileName(prefix, 1)), "failed allocation did not advance process counter");
        check(files(dir).size() == 1 && Files.readAllLines(files(dir).get(0)).size() == 1, "retry saves exactly one record");
    }
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("mml-segment-order");
        try {
            collision(Files.createDirectory(root.resolve("collision")));
            retention(Files.createDirectory(root.resolve("retention")));
            folders(Files.createDirectory(root.resolve("folders")));
            exhaustion(Files.createDirectory(root.resolve("exhaustion")));
            if (failures != 0) throw new AssertionError(failures + " failures in " + checks + " checks");
            System.out.println("PASS: session timestamp collision, segment ordering and retention: " + checks + " checks.");
        } finally {
            try (java.util.stream.Stream<Path> s = Files.walk(root)) {
                for (Path path : s.sorted(Comparator.reverseOrder()).collect(Collectors.toList())) Files.deleteIfExists(path);
            }
        }
    }
}
