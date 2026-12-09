package vip.thatiam.mml3;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

public final class QueueTest {
    private static int checks;
    private static void check(boolean ok,String what) { checks++; if(!ok)throw new AssertionError(what); }
    private static void drain(ThreadPoolExecutor worker) throws Exception {
        CountDownLatch done = new CountDownLatch(1); worker.execute(done::countDown);
        check(done.await(5,TimeUnit.SECONDS),"worker drained");
    }
    public static void main(String[] args) throws Exception {
        Path dir=Files.createTempDirectory("mml3-queue"); Context c=new Context(); Logger l=Logger.get(c);
        Field w=Logger.class.getDeclaredField("worker"); w.setAccessible(true); ThreadPoolExecutor worker=(ThreadPoolExecutor)w.get(l);
        Field q=Logger.class.getDeclaredField("queuedBytes"); q.setAccessible(true);
        try {
            l.prefs.edit().putString("folder",Uri.forPath("/tree/"+dir.toAbsolutePath()).toString()).apply();
            l.startSession(); drain(worker);
            AtomicInteger updates=new AtomicInteger(); Logger.Observer observer=updates::incrementAndGet;
            l.setObserver(observer); Handler.hold=true;
            for(int i=0;i<100;i++) l.append(LogRecord.now(LogRecord.NOTIFICATION,"app","burst "+i,"body"));
            drain(worker);check(Handler.pending()==1,"burst coalesced to one UI invalidation");
            check(c.getContentResolver().listings==0,"burst under memory cap caused no log I/O");
            Handler.release();check(updates.get()==1,"one UI callback delivered");
            l.clearObserver(observer); Handler.hold=true;
            for(int i=0;i<100;i++) l.append(LogRecord.now(LogRecord.LAUNCH,"app","hidden "+i,""));
            drain(worker);check(Handler.pending()==0,"no display callbacks while Home hidden");
            Handler.release();
            CountDownLatch pageReady = new CountDownLatch(1);
            java.util.concurrent.atomic.AtomicReference<LogStore.Page> current = new java.util.concurrent.atomic.AtomicReference<>();
            l.setObserver(observer);
            l.page(false, (page,error) -> { if(error==null) { current.set(page); pageReady.countDown(); } });
            check(pageReady.await(5,TimeUnit.SECONDS), "one catch-up page after viewer closes");
            check(current.get().rows.size()==201, "logging continued while observer suspended");
            l.clearObserver(observer);
            LogStore.Row selected = current.get().rows.stream().filter(r -> LogRecord.NOTIFICATION.equals(r.record.kind)).findFirst().get();
            CountDownLatch deleted = new CountDownLatch(1);
            l.deleteEntry(selected, error -> { if(error==null) deleted.countDown(); });
            check(deleted.await(5,TimeUnit.SECONDS), "serialized live notification deletion succeeds");
            CountDownLatch stale = new CountDownLatch(1);
            l.deleteEntry(selected, error -> { if(error!=null) stale.countDown(); });
            check(stale.await(5,TimeUnit.SECONDS), "stale delete reports failure");
            CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);
            worker.execute(()->{entered.countDown();try{release.await(5,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}});
            try {
                check(entered.await(5,TimeUnit.SECONDS),"blocked worker");
                char[] chars=new char[8192];Arrays.fill(chars,'x'); String body=new String(chars);
                for(int i=0;i<100;i++) l.append(LogRecord.now(LogRecord.NOTIFICATION,"app","large "+i,body));
                check(worker.getQueue().size()<100,"large input limited by bytes before count");
                check(q.getLong(l)<=1048576L,"queue charge within one MiB");
                check(l.error().contains("overloaded"),"rejections surfaced");
            } finally {release.countDown();}
            drain(worker); check(q.getLong(l)==0,"all queue reservations released");
            CountDownLatch saved=new CountDownLatch(1);l.save(error->{if(error==null)saved.countDown();});
            check(saved.await(5,TimeUnit.SECONDS),"pending buffer flushed");
            System.out.println("PASS: byte-bounded queue, UI burst coalescing and hidden Home behavior: "+checks+" assertions (host doubles).");
        } finally {Handler.release();worker.shutdown();worker.awaitTermination(5,TimeUnit.SECONDS);try(java.util.stream.Stream<Path> paths=Files.walk(dir)){for(Path p:paths.sorted(Comparator.reverseOrder()).collect(Collectors.toList()))Files.deleteIfExists(p);}}
    }
}
