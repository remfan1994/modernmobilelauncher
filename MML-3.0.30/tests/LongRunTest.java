package vip.thatiam.mml3;

import android.content.Context;
import android.content.ContentResolver;
import android.content.BroadcastReceiver;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.system.Os;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

/** Real host files and the same narrow Android doubles as StorageTest. */
public final class LongRunTest {
    private static int checks;
    private static final String STAMP="2026-11-25T18:00:00-08:00";
    private static boolean baseline;
    private static void check(boolean ok,String what) { checks++; if(!ok) throw new AssertionError(what); }
    private static void regression(boolean ok,String what) {
        if (baseline) { System.out.println("  BASELINE " + (ok ? "passes: " : "FAILS: ") + what); }
        else check(ok,what);
    }
    private static String folder(Path p) { return Uri.forPath("/tree/"+p.toAbsolutePath()).toString(); }
    private static LogRecord record(int i,int size) {
        char[] a=new char[size]; Arrays.fill(a,'x');
        return new LogRecord(STAMP,LogRecord.NOTIFICATION,"example.app","event "+i,new String(a));
    }
    private static List<Path> files(Path p) throws Exception {
        try(java.util.stream.Stream<Path> stream=Files.list(p)) {
            return stream.filter(x->Retention.managed(x.getFileName().toString())).sorted().collect(Collectors.toList());
        }
    }
    private static long size(Path p) throws Exception { long bytes=0;for(Path f:files(p))bytes+=Files.size(f);return bytes; }
    private static List<LogRecord> records(Path p) throws Exception {
        List<LogRecord> r=new ArrayList<>();
        for(Path f:files(p))for(String line:Files.readAllLines(f,StandardCharsets.UTF_8)) {
            LogRecord x=LogRecord.parse(line);check(x!=null,"complete parseable line");r.add(x);
        }
        return r;
    }
    private static void expectFailure(LogStore store) throws Exception {
        boolean failed=false;try{store.flush();}catch(Exception e){failed=true;}
        check(failed,"save failure reported");
    }
    private static void closed() { check(ParcelFileDescriptor.openCount()==0 && Cursor.openCount()==0,"all host descriptors and cursors closed"); }
    public static void main(String[] args) throws Exception {
        baseline=args.length>0 && "baseline".equals(args[0]);
        Path root=Files.createTempDirectory("mml-long-run");
        try {
            emptyRetries(Files.createDirectory(root.resolve("empty")));
            verificationRetries(Files.createDirectory(root.resolve("verify")));
            emptyQueryRecovery(Files.createDirectory(root.resolve("empty-query")));
            retentionRetry(Files.createDirectory(root.resolve("retention")));
            admissionAndQueue(Files.createDirectory(root.resolve("session")));
            if (!baseline) endurance(Files.createDirectory(root.resolve("endurance")));
            closed();
            System.out.println("PASS: long-run and recovery tests: "+checks+" assertions"+(baseline?" (baseline characterization; regressions above are expected)":""));
        } finally {
            try(java.util.stream.Stream<Path> paths=Files.walk(root)) {
                for(Path p:paths.sorted(Comparator.reverseOrder()).collect(Collectors.toList())) Files.deleteIfExists(p);
            }
        }
    }
    private static void emptyRetries(Path p) throws Exception {
        Context c=new Context(); LogStore store=new LogStore(c);
        Retention.Limits limits=new Retention.Limits(64,64,1);
        store.append(folder(p),limits,record(1,100)); long charge=store.pendingBytes();
        for(int i=0;i<100;i++) {
            Os.failAfter=0;expectFailure(store);
            check(store.pendingBytes()==charge,"failed write retains exact pending charge");closed();
        }
        int count=files(p).size();
        System.out.println("  100 zero-progress write failures: "+count+" files, "+size(p)+" bytes, "+c.getContentResolver().creates+" creates.");
        regression(count==1,"reuse unchanged empty segment across retries");
        store.flush();check(store.pendingBytes()==0 && records(p).size()==1,"recovery saves record once");closed();
    }
    private static void verificationRetries(Path p) throws Exception {
        Context c=new Context();ContentResolver io=c.getContentResolver();LogStore store=new LogStore(c);
        store.append(folder(p),new Retention.Limits(64,64,0),record(2,100));
        io.failFileQuery=true;
        for(int i=0;i<40;i++){expectFailure(store);closed();}
        int count=files(p).size();
        System.out.println("  40 failed file-verification queries: "+count+" files, "+io.creates+" creates.");
        regression(count==1,"failed metadata query does not multiply empty segments");
        io.failFileQuery=false;store.flush();check(records(p).size()==1,"verification recovery saves record once");closed();
    }
    private static void emptyQueryRecovery(Path p) throws Exception {
        Context c=new Context();ContentResolver io=c.getContentResolver();LogStore store=new LogStore(c);
        store.append(folder(p),new Retention.Limits(64,64,0),record(3,100));
        io.emptyFileQuery=true;expectFailure(store);
        boolean recovered=true;try{store.flush();}catch(Exception e){recovered=false;}
        regression(recovered && files(p).size()==1,"directory listing verifies candidate after empty single-file query");
        io.emptyFileQuery=false;store.flush();check(records(p).size()==1,"empty-query recovery saves record once");closed();
    }
    private static void retentionRetry(Path p) throws Exception {
        String old=Retention.sessionName(java.time.Instant.parse("2020-01-01T00:00:00Z"));
        Files.write(p.resolve(Retention.fileName(old,1)),new byte[1048577]);
        Path unrelated=p.resolve("personal.txt");Files.write(unrelated,new byte[]{42});
        Context c=new Context();LogStore store=new LogStore(c);ContentResolver io=c.getContentResolver();
        io.failList=true;boolean failed=false;
        try{store.applyLimits(folder(p),new Retention.Limits(64,64,1));}catch(Exception e){failed=true;}
        check(failed && store.pendingBytes()==0,"finite-limit request fails before scan, empty buffer");
        io.failList=false;store.flush();
        regression(size(p)<=1048576,"explicit Save retries failed finite retention with no pending records");
        check(Arrays.equals(Files.readAllBytes(unrelated),new byte[]{42}),"unrelated file unchanged");closed();
    }
    private static void drain(ThreadPoolExecutor worker) throws Exception {
        CountDownLatch done=new CountDownLatch(1);worker.execute(done::countDown);
        check(done.await(10,TimeUnit.SECONDS),"worker drained");
    }
    private static void block(ThreadPoolExecutor worker,CountDownLatch entered,CountDownLatch release)throws Exception {
        worker.execute(()->{entered.countDown();try{release.await(10,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}});
        check(entered.await(5,TimeUnit.SECONDS),"worker blocked for deterministic queue test");
    }
    private static void admissionAndQueue(Path p)throws Exception {
        Context c=new Context();Logger logger=Logger.get(c);
        Field field=Logger.class.getDeclaredField("worker");field.setAccessible(true);ThreadPoolExecutor worker=(ThreadPoolExecutor)field.get(logger);
        try {
            CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);
            block(worker,entered,release);
            AtomicReference<String> bad=new AtomicReference<>(),good=new AtomicReference<>("not delivered");
            try {
                logger.prefs.edit().putString("folder","content://wrong.provider/tree/invalid").apply();
                logger.startSession();logger.append(record(0,20),bad::set);
                // The corrected request is already queued when initial admission fails.
                logger.prefs.edit().putString("folder",folder(p)).apply();
                logger.append(record(1,20),good::set);
            } finally {release.countDown();}
            drain(worker);check(bad.get()!=null && good.get()==null,"invalid input rejected, valid input admitted");
            logger.connected(true);logger.startSession();logger.append(record(2,20));drain(worker);
            CountDownLatch save=new CountDownLatch(1);logger.save(e->{if(e==null)save.countDown();});
            check(save.await(5,TimeUnit.SECONDS),"initial save completes");
            List<LogRecord> rows=records(p);
            regression(rows.size()==3 && LogRecord.SESSION.equals(rows.get(0).kind),"one SESSION precedes recovered ordinary input");
            check(rows.get(rows.size()-2).title.equals("event 1") && rows.get(rows.size()-1).title.equals("event 2"),"ordinary input order preserved");
            CountDownLatch entered2=new CountDownLatch(1),release2=new CountDownLatch(1),pageDone=new CountDownLatch(1);
            AtomicReference<String> pageError=new AtomicReference<>("not delivered");BroadcastReceiver.PendingResult shutdown;
            block(worker,entered2,release2);
            try {
                for(int i=0;i<512;i++) logger.append(record(100+i,20));
                check(worker.getQueue().size()==512,"ordinary queue full");
                logger.page(false,(page,error)->{pageError.set(error);pageDone.countDown();});
                regression(worker.getQueue().size()==513,"one reserved Home read slot under saturated input");
                shutdown=c.shutdown();
                regression(worker.getQueue().size()==514,"shutdown still has a distinct reserved slot");
            }finally{release2.countDown();}
            check(pageDone.await(10,TimeUnit.SECONDS),"page completed or reported failure");
            regression(pageError.get()==null,"Home read succeeds after queued input drains");
            check(shutdown.await(),"shutdown completes");
            check(records(p).size()==rows.size()+512,"shutdown preserves accepted ordinary inputs");closed();
        }finally{worker.shutdown();worker.awaitTermination(10,TimeUnit.SECONDS);}
    }
    private static void endurance(Path p)throws Exception {
        Context c=new Context();ContentResolver io=c.getContentResolver();LogStore store=new LogStore(c);
        Retention.Limits limits=new Retention.Limits(256,64,1);String f=folder(p);
        Path unrelated=p.resolve("keep.txt");Files.write(unrelated,new byte[]{1,2,3});
        int count=100000,maxFiles=0;long peak=0,maxDisk=0;LogStore.Page held=null;
        long started=System.nanoTime();
        for(int i=0;i<count;i++) {
            store.append(f,limits,record(i,32+(i%481)));
            long bytes=store.pendingBytes();peak=Math.max(peak,bytes);check(bytes<=limits.memoryBytes(),"live RAM budget");
            if(i==50)held=store.page(false); // model one retained hidden Home snapshot
            if(i%25==0)check(!store.page(true).rows.isEmpty(),"visible page available under sustained input");
            if((i+1)%1000==0) {
                store.flush();closed();long disk=size(p);maxDisk=Math.max(disk,maxDisk);maxFiles=Math.max(maxFiles,files(p).size());
                check(store.pendingBytes()==0 && disk<=limits.totalBytes(),"finite retention after every checkpoint");
            }
        }
        check(held!=null && held.rows.size()==51 && held.rows.get(0).record.title.equals("event 50"),"held snapshot remains bounded and unchanged across rollovers");
        List<LogRecord> tail=records(p);check(!tail.isEmpty() && tail.size()<count,"finite retention keeps a nonempty suffix");
        for(int i=0;i<tail.size();i++) check(tail.get(i).title.equals("event "+(count-tail.size()+i)),"retained suffix in exact order");
        for(Path path:files(p))check(Files.size(path)<=limits.fileBytes(),"segment size capped");
        check(Arrays.equals(Files.readAllBytes(unrelated),new byte[]{1,2,3}),"unrelated file survives all expiry passes");
        check(io.deletes>0 && io.creates>100,"repeated real rollover and expiry");closed();
        System.out.println("  Endurance: "+count+" events; peak live charge "+peak+"/"+limits.memoryBytes()+" bytes; max retained "+maxDisk+"/"+limits.totalBytes()+" bytes at checkpoints; max "+maxFiles+" files; "+io.creates+" created, "+io.deletes+" expired; "+tail.size()+" retained consecutive records; "+((System.nanoTime()-started)/1000000)+" ms host elapsed.");
    }
}
