package vip.thatiam.mml3;

import android.app.Notification;
import android.content.Context;
import android.net.Uri;
import android.service.notification.StatusBarNotification;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

/** Reproduce failed finite-limit save recovery and call-cache identity defects. */
public final class RecoveryRegressionTest {
    private static int checks, failures;
    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) { failures++; System.out.println("FAIL: " + what); }
    }
    private static String folder(Path p) { return Uri.forPath("/tree/" + p.toAbsolutePath()).toString(); }
    private static void storage(Path dir) throws Exception {
        Context c = new Context(); LogStore store = new LogStore(c);
        Retention.Limits limits = new Retention.Limits(64,64,1);
        String f = folder(dir);
        store.applyLimits(f, limits);
        Path external = dir.resolve(Retention.fileName("MML3-session-2020-01-01_00-00-00.000Z",1));
        Files.write(external, new byte[1048577]);
        Path keep = dir.resolve("personal.txt"); Files.write(keep, new byte[]{1,2,3});
        store.append(f,limits,LogRecord.now(LogRecord.NOTIFICATION,"app","pending",""));
        LogStore.Row pending = store.page(false).rows.get(0);
        long charge = store.pendingBytes();
        c.getContentResolver().failList = true;
        boolean failed = false;
        try { store.flush(); } catch (Exception e) { failed = true; }
        check(failed, "finite save reports listing failure");
        check(store.pendingBytes() == charge && store.page(false).rows.get(0) == pending,
                "failed listing does not lose live row");
        check(Files.exists(external) && c.getContentResolver().deletes == 0,
                "failed listing does not expire files");
        check(store.deleteEntry(pending) && store.pendingBytes() == 0, "user deletes last live row");
        c.getContentResolver().failList = false;
        int scans = c.getContentResolver().listings;
        store.flush();
        check(!Files.exists(external), "empty retry enforces interrupted finite retention");
        check(c.getContentResolver().listings == scans + 1, "empty retry lists exactly once");
        check(java.util.Arrays.equals(Files.readAllBytes(keep),new byte[]{1,2,3}),"unrelated file unchanged");
        scans = c.getContentResolver().listings;
        store.flush();
        check(c.getContentResolver().listings == scans, "successful empty retry clears outstanding work");
        check(android.os.ParcelFileDescriptor.openCount()==0 && android.database.Cursor.openCount()==0,
                "no leaked storage handles");
    }
    private static Notification call(String body) {
        Notification n = new Notification(); n.category=Notification.CATEGORY_CALL;
        n.extras.putCharSequence(Notification.EXTRA_TITLE,"Call in progress");
        n.extras.putCharSequence(Notification.EXTRA_TEXT,body); return n;
    }
    private static void post(NotificationCapture capture, String key, Notification n) {
        capture.onNotificationPosted(new StatusBarNotification("dialer",key,1L,n));
    }
    private static LogStore.Page page(Logger logger) throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<LogStore.Page> result = new AtomicReference<>();
        logger.page(false,(page,error)->{ if(error==null) result.set(page); done.countDown(); });
        if(!done.await(5,TimeUnit.SECONDS)||result.get()==null) throw new AssertionError("page unavailable");
        return result.get();
    }
    private static long count(LogStore.Page p,String body) {
        return p.rows.stream().filter(row->row.record.body.equals(body)).count();
    }
    private static void calls(Path dir) throws Exception {
        NotificationCapture capture = new NotificationCapture(); Logger logger = Logger.get(capture);
        Field f=Logger.class.getDeclaredField("worker"); f.setAccessible(true);
        ThreadPoolExecutor worker=(ThreadPoolExecutor)f.get(logger);
        try {
            logger.prefs.edit().putString("folder",folder(dir)).apply(); capture.onListenerConnected();
            post(capture,"literal",call("Alice #"));
            post(capture,"literal",call("Alice 0:00"));
            post(capture,"literal",call("Alice 0:01"));
            post(capture,"literal",call("Alice #"));
            LogStore.Page p=page(logger);
            check(count(p,"Alice #")==2, "literal hash state is not confused with timer placeholder");
            check(count(p,"Alice 0:00")==1, "timer after literal hash is captured");
            check(count(p,"Alice 0:01")==0, "ordinary timer tick is still deduplicated");
            post(capture,"escaped",call("Bob #T"));
            post(capture,"escaped",call("Bob 0:00"));
            post(capture,"escaped",call("Bob 0:01"));
            p=page(logger);
            check(count(p,"Bob #T")==1 && count(p,"Bob 0:00")==1 && count(p,"Bob 0:01")==0,
                    "literal escape token cannot collide with a timer");
            post(capture,"broken",call("Carol 0:00"));
            Notification malformed=call("");
            malformed.extras.putCharSequence(Notification.EXTRA_TEXT,new CharSequence() {
                public int length() { throw new IllegalStateException("malformed extras"); }
                public char charAt(int i) { throw new IllegalStateException("malformed extras"); }
                public CharSequence subSequence(int a,int b) { throw new IllegalStateException("malformed extras"); }
            });
            post(capture,"broken",malformed);
            post(capture,"broken",call("Carol 0:01"));
            post(capture,"broken",call("Carol 0:02"));
            p=page(logger);
            check(count(p,"[Text unavailable]")==1, "malformed event remains captured without an action");
            check(count(p,"Carol 0:00")==1 && count(p,"Carol 0:01")==1,
                    "first valid update after malformed event is captured");
            check(count(p,"Carol 0:02")==0, "timer dedup resumes after malformed event");
            post(capture,"missing",call("Dana 0:00"));
            post(capture,"missing",null);
            post(capture,"missing",call("Dana 0:01"));
            post(capture,"missing",call("Dana 0:02"));
            p=page(logger);
            check(count(p,"Dana 0:00")==1 && count(p,"Dana 0:01")==1,
                    "first valid update after missing payload is captured");
            check(count(p,"Dana 0:02")==0, "timer dedup resumes after missing payload");
            check(p.rows.stream().filter(row->LogRecord.SESSION.equals(row.record.kind)).count()==1,
                    "single process session marker");
        } finally { capture.onDestroy(); worker.shutdown(); worker.awaitTermination(5,TimeUnit.SECONDS); }
    }
    public static void main(String[] args) throws Exception {
        Path root=Files.createTempDirectory("mml-recovery-regression");
        try {
            storage(Files.createDirectory(root.resolve("storage")));
            calls(Files.createDirectory(root.resolve("calls")));
            if(failures!=0) throw new AssertionError(failures+" failures in "+checks+" checks");
            System.out.println("PASS: interrupted retention and call-cache recovery: "+checks+" checks.");
        } finally {
            try(java.util.stream.Stream<Path> p=Files.walk(root)) {
                for(Path f:p.sorted(Comparator.reverseOrder()).collect(Collectors.toList())) Files.deleteIfExists(f);
            }
        }
    }
}
