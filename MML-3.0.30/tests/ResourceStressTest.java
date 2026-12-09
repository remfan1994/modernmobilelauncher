package vip.thatiam.mml3;

import android.content.Context;
import android.content.ContentResolver;
import android.net.Uri;
import android.os.Handler;
import android.os.SystemClock;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Arrays;
import java.util.Comparator;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/** Same workloads against baseline and maintenance release. Host files and Android doubles. */
public final class ResourceStressTest {
    private static boolean baseline;
    private static int checks;
    private static final String STAMP = "2026-11-25T15:57:43-08:00";
    private static String folder(Path p) { return Uri.forPath("/tree/" + p.toAbsolutePath()).toString(); }
    private static void check(boolean ok, String what) { checks++; if (!ok) throw new AssertionError(what); }
    private static void improved(boolean ok, String what) { if (!baseline) check(ok, what); }
    private static String repeat(char c, int n) { char[] a=new char[n]; Arrays.fill(a,c); return new String(a); }
    private static LogRecord big(int n) { return new LogRecord(STAMP,LogRecord.NOTIFICATION,"app","event "+n,repeat('x',8192)); }
    private static void drain(ThreadPoolExecutor w) throws Exception {
        CountDownLatch done=new CountDownLatch(1); w.execute(done::countDown); check(done.await(10,TimeUnit.SECONDS),"worker drain");
    }
    private static long count(Path p) throws Exception { try(java.util.stream.Stream<Path> f=Files.list(p)){return f.count();} }
    public static void main(String[] args) throws Exception {
        baseline=args.length>0 && "baseline".equals(args[0]);
        Path root=Files.createTempDirectory("mml-resource");
        try {
            storm(Files.createDirectory(root.resolve("storm")));
            directory(Files.createDirectory(root.resolve("directory")));
            cleanup(Files.createDirectory(root.resolve("cleanup")));
            previews();
            System.out.println("PASS: resource stress test, "+checks+" assertions ("+(baseline?"baseline characterization":"fixed")+").");
        } finally { try(java.util.stream.Stream<Path> paths=Files.walk(root)){for(Path p:paths.sorted(Comparator.reverseOrder()).collect(Collectors.toList()))Files.deleteIfExists(p);} }
    }
    private static void storm(Path p) throws Exception {
        Context c=new Context(); Logger l=Logger.get(c); ContentResolver io=c.getContentResolver();
        Field wf=Logger.class.getDeclaredField("worker");wf.setAccessible(true);ThreadPoolExecutor w=(ThreadPoolExecutor)wf.get(l);
        Field sf=Logger.class.getDeclaredField("store");sf.setAccessible(true);LogStore s=(LogStore)sf.get(l);
        try {
            l.prefs.edit().putString("folder",folder(p)).putInt("memory_kib",64).apply();
            l.startSession(); for(int i=0;i<3;i++)l.append(big(i)); drain(w);
            long bytes=s.pendingBytes(); check(bytes>49000 && bytes<65536,"near full RAM");
            AtomicInteger invalidations=new AtomicInteger();l.setObserver(invalidations::incrementAndGet);
            io.failCreate=true; int start=io.listings,attempts=io.createAttempts;
            SystemClock.now=100000;
            for(int i=0;i<1000;i++) { l.append(big(100+i)); drain(w); }
            int scans=io.listings-start, creates=io.createAttempts-attempts, updates=invalidations.get();
            System.out.println("  Full RAM + unavailable directory, 1000 events: "+scans+" directory scans, "+creates+" create attempts, "+updates+" UI invalidations.");
            check(s.pendingBytes()==bytes,"no eviction on failed saves"); check(count(p)==0,"no files created");
            improved(scans==1 && creates==1,"one automatic attempt per cooldown"); improved(updates==0,"rejected events do not invalidate unchanged Home");
            // Small records can still use the remaining space even after a failed save.
            l.append(new LogRecord(STAMP,LogRecord.NOTIFICATION,"app","fits","small"));drain(w);
            check(s.pendingBytes()>bytes && s.pendingBytes()<65536,"remaining free RAM stays usable");
            check(io.listings==start+scans,"small record does not trigger storage work");
            // Time alone must not trigger a retry. The next input after the interval may retry.
            SystemClock.now+=5000; int before=io.listings; drain(w); check(io.listings==before,"no background retry");
            l.append(big(2000));drain(w);check(io.listings==before+1,"next event can retry after cooldown");
            // Explicit save must bypass the cooldown and preserve the original records.
            io.failCreate=false; CountDownLatch saved=new CountDownLatch(1);l.save(e->{if(e==null)saved.countDown();});
            check(saved.await(10,TimeUnit.SECONDS),"explicit save bypasses delay");drain(w);
            check(s.pendingBytes()==0,"saved original pending batch");
            Path file;try(java.util.stream.Stream<Path> stream=Files.list(p)){file=stream.findFirst().get();}
            check(Files.readAllLines(file).size()==5,"no duplicate or lost admitted records");
            // Shutdown must bypass the delay as well, not wait for a future event.
            for(int i=0;i<3;i++)l.append(big(3000+i));drain(w);
            io.failCreate=true;
            // Moving the current file forces a new creation attempt on overflow.
            Path moved=p.resolve("backup.txt");Files.move(file,moved);
            l.append(big(3003));drain(w);check(s.pendingBytes()>49000,"failed rollover retains three entries");
            io.failCreate=false;
            check(c.shutdown().await(),"shutdown finishes while cooldown has not elapsed");
            check(s.pendingBytes()==0,"shutdown bypasses automatic save delay");
            check(Files.readAllLines(moved).size()==5,"moved archive preserved");
            Path next;try(java.util.stream.Stream<Path> stream=Files.list(p)){next=stream.filter(x->!x.equals(moved)).findFirst().get();}
            check(Files.readAllLines(next).size()==3,"shutdown saves all pending entries to fresh segment");
        } finally {w.shutdown();w.awaitTermination(10,TimeUnit.SECONDS);Handler.release();}
    }
    private static void directory(Path p) throws Exception {
        String session=Retention.sessionName(Instant.parse("2020-01-01T00:00:00Z"));
        for(int i=1;i<=1500;i++) Files.write(p.resolve(Retention.fileName(session,i)),new byte[]{'x','\n'});
        Context c=new Context();ContentResolver io=c.getContentResolver();LogStore s=new LogStore(c);
        Retention.Limits l=new Retention.Limits(64,0,0);String f=folder(p);
        for(int i=0;i<40;i++){s.append(f,l,big(i));s.flush();}
        System.out.println("  Unlimited disk, 1500 prior files, 40 saves: "+io.listings+" directory scans, "+io.listedRows+" enumerated rows, "+io.queries+" total provider queries.");
        improved(io.listings==1 && io.listedRows==1500,"only initial full enumeration");check(count(p)==1501,"no historical files expired");
        Path file;try(java.util.stream.Stream<Path> stream=Files.list(p)){file=stream.filter(x->!x.getFileName().toString().startsWith(session)).findFirst().get();}
        java.util.List<String> rows=Files.readAllLines(file);check(rows.size()==40,"all batches in same session file");
        for(int i=0;i<40;i++)check(LogRecord.parse(rows.get(i)).title.equals("event "+i),"order preserved");
        // Enabling a finite cap must still enumerate the directory.
        int before=io.listings;s.applyLimits(f,new Retention.Limits(64,1024,1));check(io.listings==before+1,"finite retention checks whole directory");
    }
    private static void cleanup(Path p) throws Exception {
        // Simulate a batch that fits the active file but pushes total over cap.
        String old=Retention.sessionName(Instant.parse("2020-01-01T00:00:00Z"));
        Files.write(p.resolve(Retention.fileName(old,1)),new byte[1048570]);
        Context c=new Context();ContentResolver io=c.getContentResolver();LogStore s=new LogStore(c);
        s.append(folder(p),new Retention.Limits(64,64,1),big(1));io.failDelete=true;
        boolean failed=false;try{s.flush();}catch(Exception e){failed=true;}
        check(failed && s.pendingBytes()==0 && count(p)==2,"write succeeds but retention fails");
        io.failDelete=false;s.flush();
        System.out.println("  Explicit save after failed expiry with empty buffer: "+count(p)+" files remain (expected 1).");
        improved(count(p)==1,"explicit save completes outstanding expiry");
    }
    private static void previews() throws Exception {
        String title=repeat('\t',4096), body=repeat('\n',8192);
        LogRecord r=new LogRecord(STAMP,LogRecord.NOTIFICATION,"app",title,body);
        // Warm both the JIT and date formatter. Consume results to prevent dead-code removal.
        long sum=0;for(int i=0;i<10000;i++)sum+=r.displayRow(false).hashCode();
        try {
            java.lang.management.ThreadMXBean bean=ManagementFactory.getThreadMXBean();
            Class<?> type=Class.forName("com.sun.management.ThreadMXBean");
            if(type.isInstance(bean)&&(Boolean)type.getMethod("isThreadAllocatedMemorySupported").invoke(bean)) {
                type.getMethod("setThreadAllocatedMemoryEnabled",boolean.class).invoke(bean,true);
                java.lang.reflect.Method allocated=type.getMethod("getThreadAllocatedBytes",long.class);
                long id=Thread.currentThread().getId(), before=(Long)allocated.invoke(bean,id);
                for(int i=0;i<10000;i++)sum+=r.displayRow(false).hashCode();
                long bytes=(Long)allocated.invoke(bean,id)-before;
                System.out.println("  10000 max-title/body Full previews: "+bytes+" allocated host bytes; checksum "+sum+".");
                improved(bytes<150000000L,"bounded preview avoids whole-message copies");
            } else System.out.println("  Host allocation counter unavailable.");
        } catch(ReflectiveOperationException|UnsupportedOperationException|SecurityException e) {
            System.out.println("  Host allocation counter unavailable: "+e.getClass().getSimpleName());
        }
        // Compare the new bounded formatter with an independent, deliberately
        // unbounded reference across boundary lengths, whitespace and surrogates.
        String[] fields={"", "a", "line\nnext\t\r", repeat('z',239), repeat('x',240),repeat('y',241), repeat('x',224)+"\ud83d\ude00"+repeat('a',200),title,body};
        for(String a:fields)for(String b:fields){
            LogRecord x=new LogRecord(STAMP,LogRecord.NOTIFICATION,"app",a,b);
            String h=x.title.isEmpty()?x.pkg:x.title;
            String summary=("\u25cb\u00a0"+h+"  Nov 25, 15:57"+(x.body.isEmpty()?"":"  "+x.body)+"  NOTIFICATION").replace('\n',' ').replace('\r',' ').replace('\t',' ');
            if(summary.length()>240){int end=225;if(Character.isHighSurrogate(summary.charAt(end-1)))end--;summary=summary.substring(0,end)+" [truncated]";}
            check(x.displayRow(false).equals(summary),"bounded compact preview matches reference");
        }
    }
}
