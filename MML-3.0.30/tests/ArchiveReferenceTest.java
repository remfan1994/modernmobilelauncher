package vip.thatiam.mml3;

import android.content.Context;
import android.content.ContentResolver;
import android.net.Uri;
import android.system.Os;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.atomic.AtomicReference;

/** Home's archive boundary is a reference, not a new event or a disk mirror. */
public final class ArchiveReferenceTest {
    private static int checks;
    private static void check(boolean ok, String why) { checks++; if (!ok) throw new AssertionError(why); }
    private static String folder(Path p) { return Uri.forPath("/tree/" + p.toAbsolutePath()).toString(); }
    private static final Retention.Limits LIMIT = new Retention.Limits(64,64,0);
    private static final String STAMP = "2026-11-27T10:00:00-08:00";
    private static LogRecord row(int i, int size) {
        char[] a = new char[size]; Arrays.fill(a,'x');
        return new LogRecord(STAMP, LogRecord.NOTIFICATION,"example.app","event " + i,new String(a));
    }
    private static List<Path> archives(Path p) throws Exception {
        try (java.util.stream.Stream<Path> paths = Files.list(p)) {
            return paths.filter(f -> Retention.managed(f.getFileName().toString())).sorted().collect(Collectors.toList());
        }
    }
    private static void reference(LogStore s, String expected) {
        for (boolean filter : new boolean[]{false,true}) {
            LogStore.Page page = s.page(filter);
            check(page.previousFile.equals(expected), "correct reference in both views: " + expected);
            check(page.archiveFooter.equals(expected.isEmpty() ? "" : "Previous saved log:\n" + expected), "unambiguous label");
        }
    }
    private static String name(Path p) { return p.getFileName().toString(); }
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("mml-archive-boundary");
        try {
            Path a = Files.createDirectory(root.resolve("first"));
            Path b = Files.createDirectory(root.resolve("second"));
            Context c = new Context(); ContentResolver io = c.getContentResolver();
            LogStore s = new LogStore(c); String fa = folder(a), fb = folder(b);
            s.append(fa,LIMIT,row(0,8192));
            s.refreshPreviousFile(); reference(s, "");
            int scans = io.listings, opens = io.opens;
            s.append(fa,LIMIT,row(1,8192)); s.append(fa,LIMIT,row(2,8192));
            check(s.page(false).rows.size()==3 && s.page(true).rows.size()==3,"no synthetic entry");
            check(io.listings==scans && io.opens==opens,"ordinary appends and page refreshes do not inspect files");
            s.append(fa,LIMIT,row(3,8192));
            check(s.page(false).rows.size()==3 && archives(a).size()==1,"FIFO overflow saves only one row");
            Path first = archives(a).get(0); reference(s,name(first));
            check(Files.readAllLines(first).size()==1 && LogRecord.parse(Files.readAllLines(first).get(0)).title.equals("event 0"),"footer points to actual saved oldest event");
            byte[] firstLine = Files.readAllBytes(first);
            for (int i=4;i<40;i++) s.append(fa,LIMIT,row(i,8192));
            List<Path> files = archives(a);
            check(files.size()>1,"rotated file");
            Path last = files.get(files.size()-1); reference(s,name(last));
            check(Arrays.equals(firstLine,Arrays.copyOf(Files.readAllBytes(first),firstLine.length)),"completed record bytes unchanged");
            s.flush(); files = archives(a); last = files.get(files.size()-1);
            check(s.page(false).rows.isEmpty(),"manual save drains live rows, not footer"); reference(s,name(last));
            // Restart and select existing archive without reopening it for append.
            LogStore next = new LogStore(c); next.append(fa,LIMIT,LogRecord.sessionStart());
            next.refreshPreviousFile(); reference(next,name(last));
            check(next.page(false).rows.size()==1,"restart shows only new live session and separate reference");
            byte[] saved = Files.readAllBytes(last);
            next.flush(); check(Arrays.equals(saved,Files.readAllBytes(last)),"new session leaves previous file unchanged");
            // A new managed filename from a failed first write is not an archive.
            String prefix = "MML3-session-9999-01-01_00-00-00.000Z";
            Path fragment = a.resolve(Retention.fileName(prefix,1));
            Path empty = a.resolve(Retention.fileName(prefix,2));
            Files.write(fragment,"torn write".getBytes(StandardCharsets.UTF_8)); Files.createFile(empty);
            LogStore restart = new LogStore(c); restart.append(fa,LIMIT,row(90,20));
            restart.refreshPreviousFile();
            List<Path> all = archives(a).stream().filter(f -> !f.equals(fragment) && !f.equals(empty)).collect(Collectors.toList());
            Path actual = all.get(all.size()-1); reference(restart,name(actual));
            Files.delete(actual); restart.refreshPreviousFile();
            reference(restart,name(all.get(all.size()-2)));
            io.failList=true; restart.refreshPreviousFile();
            check(restart.page(false).previousFile.isEmpty() && restart.page(false).archiveFooter.contains("unavailable"),"inaccessible folder is not falsely reported as no archive");
            check(restart.page(false).rows.size()==1,"read failure does not remove live history");
            io.failList=false; restart.refreshPreviousFile(); reference(restart,name(all.get(all.size()-2)));
            // Failed switch keeps the old folder and its archive reference.
            io.failCreate=true;
            try { restart.applyLimits(fb,LIMIT); throw new AssertionError("switch should fail"); }
            catch (java.io.IOException expected) { checks++; }
            reference(restart,name(all.get(all.size()-2)));
            io.failCreate=false; restart.applyLimits(fb,LIMIT); restart.refreshPreviousFile(); reference(restart,"");
            restart.append(fb,LIMIT,row(91,30));
            Os.failAfter=5;
            try { restart.flush(); throw new AssertionError("partial write should fail"); }
            catch (java.io.IOException expected) { checks++; }
            restart.refreshPreviousFile(); reference(restart,"");
            check(restart.page(false).rows.size()==1,"partial write retains row and has no false footer");
            restart.flush(); List<Path> newFiles=archives(b); reference(restart,name(newFiles.get(newFiles.size()-1)));
            check(restart.page(false).rows.isEmpty(),"retry saves row");
            // Exercise the production worker's explicitly refreshed page API.
            Context workerContext = new Context(); Logger logger = Logger.get(workerContext);
            logger.prefs.edit().putString("folder",fb).apply(); logger.startSession();
            java.lang.reflect.Field field = Logger.class.getDeclaredField("worker"); field.setAccessible(true);
            ThreadPoolExecutor worker = (ThreadPoolExecutor)field.get(logger);
            try {
                CountDownLatch done = new CountDownLatch(1);
                AtomicReference<LogStore.Page> page = new AtomicReference<>();
                logger.page(true,true,(p,e)->{ page.set(p); done.countDown(); });
                check(done.await(5,TimeUnit.SECONDS) && page.get()!=null,"worker returned a refreshed page");
                check(page.get().previousFile.equals(name(newFiles.get(newFiles.size()-1))),"worker resolves prior archive on open");
                check(page.get().rows.size()==1,"worker archive reference not counted as record");
            } finally { worker.shutdown(); worker.awaitTermination(5,TimeUnit.SECONDS); }
            check(android.os.ParcelFileDescriptor.openCount()==0 && android.database.Cursor.openCount()==0,"no leaked descriptor or cursor");
            System.out.println("PASS: archive reference, FIFO, rollover, restart, folder switch, missing file and partial write: " + checks + " assertions.");
        } finally {
            try (java.util.stream.Stream<Path> paths=Files.walk(root)) {
                for(Path p:paths.sorted(Comparator.reverseOrder()).collect(Collectors.toList())) Files.deleteIfExists(p);
            }
        }
    }
}
