package vip.thatiam.mml3;

import android.content.Context;
import android.net.Uri;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Collectors;

/** Regression cases for directory scans that formerly left a stale reference. */
public final class ArchiveRegressionTest {
    private static int checks, failures;
    private static void check(boolean ok, String why) {
        checks++;
        if (!ok) { failures++; System.out.println("FAIL: " + why); }
    }
    private static String folder(Path p) { return Uri.forPath("/tree/" + p.toAbsolutePath()).toString(); }
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("mml-archive-regression");
        try {
            Path a = Files.createDirectory(root.resolve("a"));
            Path b = Files.createDirectory(root.resolve("b"));
            Context c = new Context(); LogStore store = new LogStore(c);
            Retention.Limits limit = new Retention.Limits(64, 64, 32);
            String older = Retention.fileName("MML3-session-2020-01-01_00-00-00.000Z", 1);
            String newer = Retention.fileName("MML3-session-2020-01-02_00-00-00.000Z", 1);
            byte[] line = LogRecord.now(LogRecord.NOTIFICATION, "example.app", "saved", "body").bytes();
            Files.write(a.resolve(older), line); Files.write(a.resolve(newer), line);
            store.applyLimits(folder(a), limit);
            check(store.page(false).previousFile.equals(newer), "initial explicit finite settings scan discovers an existing archive");
            store.refreshPreviousFile();
            check(store.page(false).previousFile.equals(newer), "explicit Home refresh selects newest archive");
            store.append(folder(a), limit, LogRecord.now(LogRecord.NOTIFICATION, "example.app", "live", "body"));
            long liveBytes = store.pendingBytes();
            Files.write(a.resolve(newer), "torn".getBytes(StandardCharsets.UTF_8));
            int scans = c.getContentResolver().listings;
            store.applyLimits(folder(a), limit);
            check(store.page(false).previousFile.equals(older), "ordinary finite scan rejects nonempty externally truncated archive");
            check(c.getContentResolver().listings == scans + 1, "reconciliation uses existing directory listing");
            check(store.pendingBytes() == liveBytes && store.page(false).rows.size() == 1, "reference repair preserves pending entries");
            check(Files.size(a.resolve(newer)) == 4 && java.util.Arrays.equals(line, Files.readAllBytes(a.resolve(older))), "no archive rewritten or deleted during reference repair");
            c.getContentResolver().failList = true;
            store.refreshPreviousFile();
            check(store.page(false).archiveFooter.contains("unavailable"), "failed Home inspection reports unavailable");
            c.getContentResolver().failList = false;
            store.applyLimits(folder(a), limit);
            check(store.page(false).previousFile.equals(older) && !store.page(false).archiveFooter.contains("unavailable"), "successful existing scan recovers unavailable reference");
            Files.delete(a.resolve(older));
            store.applyLimits(folder(a), limit);
            check(store.page(false).previousFile.isEmpty() && store.page(false).archiveFooter.isEmpty(), "no reference when only a fragment remains");
            Files.write(b.resolve(older), line);
            store.applyLimits(folder(b), limit);
            check(store.page(false).previousFile.equals(older), "explicit folder switch discovers destination reference without an extra Home refresh");
            check(store.page(false).rows.isEmpty(), "folder switch saved original pending record");
            check(java.util.Arrays.equals(line, Files.readAllBytes(b.resolve(older))), "destination archive unchanged");
            int opens = c.getContentResolver().opens;
            scans = c.getContentResolver().listings;
            store.applyLimits(folder(b), limit);
            check(c.getContentResolver().opens == opens && c.getContentResolver().listings == scans + 1, "unchanged reference metadata does not reopen archive");
            check(android.os.ParcelFileDescriptor.openCount()==0 && android.database.Cursor.openCount()==0,"no leaked resources");
            if (failures != 0) throw new AssertionError(failures + " failures of " + checks);
            System.out.println("PASS: archive metadata regression: " + checks + " checks.");
        } finally {
            try (java.util.stream.Stream<Path> paths = Files.walk(root)) {
                for (Path p : paths.sorted(Comparator.reverseOrder()).collect(Collectors.toList())) Files.deleteIfExists(p);
            }
        }
    }
}
