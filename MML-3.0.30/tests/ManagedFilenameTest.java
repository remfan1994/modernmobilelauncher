package vip.thatiam.mml3;

import android.content.Context;
import android.net.Uri;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Arrays;
import java.util.Comparator;
import java.util.stream.Collectors;

/** Reject names that the writer could never have generated. */
public final class ManagedFilenameTest {
    private static int checks, failures;
    private static void check(boolean ok, String label) {
        checks++;
        if (!ok) { failures++; System.out.println("FAIL: " + label); }
    }
    private static String name(String stamp, String segment) {
        return "MML3-session-" + stamp + "Z-" + segment + ".log.txt";
    }
    private static String folder(Path dir) { return Uri.forPath("/tree/" + dir.toAbsolutePath()).toString(); }
    private static final String[] INVALID = {
        name("2025-02-29_00-00-00.000", "00000001"),
        name("2100-02-29_00-00-00.000", "00000001"),
        name("2024-02-30_00-00-00.000", "00000001"),
        name("2024-04-31_00-00-00.000", "00000001"),
        name("2024-00-01_00-00-00.000", "00000001"),
        name("2024-13-01_00-00-00.000", "00000001"),
        name("2024-01-00_00-00-00.000", "00000001"),
        name("2024-01-01_24-00-00.000", "00000001"),
        name("2024-01-01_00-60-00.000", "00000001"),
        name("2024-01-01_00-00-60.000", "00000001"),
        name("2024-01-01_00-00-00.000", "00000000")
    };
    private static void classification() {
        for (String s : INVALID) check(!Retention.managed(s), "reject impossible name " + s);
        for (String s : Arrays.asList(
                name("2024-02-29_23-59-59.999", "00000001"),
                name("2000-02-29_00-00-00.000", "99999999"),
                name("9999-12-31_23-59-59.999", "00000001"),
                name("1970-01-01_00-00-00.000", "00000001"),
                Retention.fileName(Retention.sessionName(Instant.now()), 17)))
            check(Retention.managed(s), "valid writer name " + s);
        for (String s : Arrays.asList(null, "", "notes.txt", "MML3-session-2024-01-01_00-00-00.000Z-00000001.log.txt.bak"))
            check(!Retention.managed(s), "reject nonmatching name " + s);
    }
    private static void expiry(Path dir) throws Exception {
        Context c = new Context(); LogStore store = new LogStore(c);
        String f = folder(dir);
        byte[] unrelated = new byte[262144]; Arrays.fill(unrelated, (byte) 91);
        for (String invalid : INVALID) Files.write(dir.resolve(invalid), unrelated);
        Path valid = dir.resolve(name("2026-01-01_00-00-00.000", "00000001"));
        byte[] saved = LogRecord.now(LogRecord.NOTIFICATION,"app","old valid","body").bytes();
        Files.write(valid, saved);
        Retention.Limits limits = new Retention.Limits(64, 64, 1);
        store.applyLimits(f, limits);
        for (String invalid : INVALID) {
            Path path = dir.resolve(invalid);
            check(Files.exists(path) && Arrays.equals(Files.readAllBytes(path), unrelated), "retention leaves invalid name unchanged " + invalid);
        }
        check(c.getContentResolver().deletes == 0, "invalid names do not count toward retention cap");
        check(Files.exists(valid) && Arrays.equals(Files.readAllBytes(valid), saved), "valid archive not expired by unrelated bytes");
        store.append(f, limits, LogRecord.now(LogRecord.NOTIFICATION,"app","new valid","body")); store.flush();
        check(store.pendingBytes() == 0, "ordinary save still works with lookalike files present");
        check(c.getContentResolver().deletes == 0, "ordinary save does not delete unrelated files");
        // A genuinely managed over-budget file still expires under the old policy.
        Path tooLarge = dir.resolve(name("2020-01-01_00-00-00.000", "00000001"));
        Files.write(tooLarge, new byte[1048577]);
        int deletes = c.getContentResolver().deletes;
        store.applyLimits(f, limits);
        check(!Files.exists(tooLarge) && c.getContentResolver().deletes == deletes + 1, "normal retention still expires managed file");
        check(android.os.ParcelFileDescriptor.openCount() == 0 && android.database.Cursor.openCount() == 0, "handles released");
    }
    private static void discovery(Path dir) throws Exception {
        String valid = name("2020-01-01_00-00-00.000", "00000001");
        String badDate = name("9999-99-99_00-00-00.000", "00000001");
        String badSegment = name("9999-01-01_00-00-00.000", "00000000");
        byte[] record = LogRecord.now(LogRecord.NOTIFICATION,"app","saved","body").bytes();
        for (String s : Arrays.asList(valid, badDate, badSegment)) Files.write(dir.resolve(s),record);
        LogStore store = new LogStore(new Context());
        store.applyLimits(folder(dir),new Retention.Limits(64,64,0));
        store.refreshPreviousFile();
        check(store.page(false).previousFile.equals(valid), "impossible timestamp cannot hide valid saved filename");
        Files.delete(dir.resolve(badDate)); store.refreshPreviousFile();
        check(store.page(false).previousFile.equals(valid), "zero segment cannot hide valid saved filename");
        check(Arrays.equals(Files.readAllBytes(dir.resolve(badSegment)),record), "discovery does not modify lookalike file");
    }
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("mml-managed-filename");
        try {
            classification(); expiry(Files.createDirectory(root.resolve("expiry"))); discovery(Files.createDirectory(root.resolve("discovery")));
            if (failures != 0) throw new AssertionError(failures + " failures in " + checks + " checks");
            System.out.println("PASS: strict managed filename boundary, retention and archive discovery: " + checks + " checks.");
        } finally {
            try (java.util.stream.Stream<Path> stream = Files.walk(root)) {
                for (Path p : stream.sorted(Comparator.reverseOrder()).collect(Collectors.toList())) Files.deleteIfExists(p);
            }
        }
    }
}
