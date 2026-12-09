package vip.thatiam.mml3;

import android.content.Context;
import android.net.Uri;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

/** Previous sessions can have future-looking timestamps after a clock correction. */
public final class ClockRetentionTest {
    private static int checks, failures;
    private static boolean baseline;
    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) { failures++; if (!baseline) throw new AssertionError(what); System.out.println("  BASELINE FAIL: " + what); }
    }
    public static void main(String[] args) throws Exception {
        baseline = args.length > 0 && args[0].equals("baseline");
        Path dir = Files.createTempDirectory("mml-clock-retention");
        try {
            Path old = dir.resolve(Retention.fileName("MML3-session-9999-01-01_00-00-00.000Z", 1));
            Files.write(old, new byte[900 * 1024]);
            Path personal = dir.resolve("keep.txt"); Files.write(personal, new byte[]{1,2,3});
            Context c = new Context(); LogStore s = new LogStore(c);
            String folder = Uri.forPath("/tree/" + dir.toAbsolutePath()).toString();
            Retention.Limits limits = new Retention.Limits(64,64,1);
            char[] text = new char[8192]; Arrays.fill(text, 'x');
            for (int i=0; i<30; i++) s.append(folder, limits,
                new LogRecord("2026-11-25T18:00:00-08:00",LogRecord.NOTIFICATION,"example.app","event " + i,new String(text)));
            s.flush();
            check(!Files.exists(old), "older process archive expires before current session segments despite clock rollback");
            List<Path> files;
            try (java.util.stream.Stream<Path> p = Files.list(dir)) {
                files = p.filter(x -> !x.equals(old) && Retention.managed(x.getFileName().toString())).sorted().collect(Collectors.toList());
            }
            int records = 0; long bytes = Files.exists(old) ? Files.size(old) : 0;
            boolean ordered = true;
            for (Path file : files) {
                bytes += Files.size(file);
                for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                    LogRecord r = LogRecord.parse(line);
                    ordered &= r != null && r.title.equals("event " + records); records++;
                }
            }
            check(records == 30 && ordered, "all thirty new records retained in order");
            check(bytes <= limits.totalBytes(), "finite archive cap holds");
            check(Arrays.equals(Files.readAllBytes(personal),new byte[]{1,2,3}), "unrelated file preserved");
            // Current-session segments still expire in sequence once they alone exceed the cap.
            for (int i=30; i<200; i++) s.append(folder, limits,
                new LogRecord("2026-11-25T18:00:00-08:00",LogRecord.NOTIFICATION,"example.app","event " + i,new String(text)));
            s.flush();
            try (java.util.stream.Stream<Path> p = Files.list(dir)) {
                files = p.filter(x -> Retention.managed(x.getFileName().toString())).sorted().collect(Collectors.toList());
            }
            int last = -1; records = 0; bytes = 0; ordered = true;
            for (Path file : files) {
                bytes += Files.size(file);
                if (file.equals(old)) { ordered = false; continue; }
                for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                    LogRecord r = LogRecord.parse(line);
                    if (r == null) { ordered = false; continue; }
                    int id = Integer.parseInt(r.title.substring(6));
                    if (last != -1 && id != last + 1) ordered = false;
                    last = id; records++;
                }
            }
            check(ordered && last == 199 && records < 200 && records > 0, "newest contiguous records retained after current-session expiry");
            check(bytes <= limits.totalBytes(), "cap holds after current-session expiry");
            check(android.os.ParcelFileDescriptor.openCount() == 0 && android.database.Cursor.openCount() == 0, "no outstanding descriptor or cursor");
            System.out.println((baseline ? "BASELINE: " + failures + " failures in " : "PASS: clock rollback and retention: ") + checks + " checks.");
        } finally {
            try (java.util.stream.Stream<Path> p = Files.walk(dir)) {
                for (Path f : p.sorted(Comparator.reverseOrder()).collect(Collectors.toList())) Files.deleteIfExists(f);
            }
        }
    }
}
