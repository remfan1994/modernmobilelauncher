package vip.thatiam.mml3;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.stream.Collectors;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Production Logger and ShareActivity, real host files and Android doubles. */
public final class LoggerTest {
    private static int checks;
    private static void check(boolean ok,String label) { checks++; if(!ok)throw new AssertionError(label); }
    private static void waitFor(CountDownLatch latch,String label) throws Exception { check(latch.await(5,TimeUnit.SECONDS),label); }
    private static void drain(Logger l) throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        l.page(false,(page,error)-> { if(error==null)done.countDown(); }); waitFor(done,"worker drained");
    }
    private static List<String> lines(Path p) throws Exception {
        List<String> rows = new ArrayList<>();
        try(java.util.stream.Stream<Path> paths=Files.list(p)) {
            for(Path f:paths.filter(x->Retention.managed(x.getFileName().toString())).sorted().collect(Collectors.toList())) rows.addAll(Files.readAllLines(f));
        }
        return rows;
    }
    private static ShareActivity share(String action,String text,Bundle state) {
        Toast.last=null; ShareActivity a=new ShareActivity();
        a.setIntent(new Intent(action).setType("text/plain").putExtra(Intent.ACTION_SEND.equals(action)?Intent.EXTRA_TEXT:Intent.EXTRA_PROCESS_TEXT,text));
        a.onCreate(state);return a;
    }
    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("mml3-logger"); Context c = new Context(); Logger l=Logger.get(c);
        Field field=Logger.class.getDeclaredField("worker");field.setAccessible(true);ThreadPoolExecutor worker=(ThreadPoolExecutor)field.get(l);
        try {
            ShareActivity a=share(Intent.ACTION_SEND,"before setup",null);
            check(a.isFinishing() && Toast.last.contains("Choose a log directory"),"no silent loss before setup");
            l.prefs.edit().putString("folder",Uri.forPath("/tree/"+dir.toAbsolutePath()).toString()).apply();
            l.startSession(); l.startSession(); l.connected(true); l.connected(false);l.connected(true);
            l.append(LogRecord.now(LogRecord.NOTIFICATION,"app","first","body"));
            drain(l); check(lines(dir).isEmpty(),"startup and ordinary events cause no log file I/O below budget");
            check(c.getContentResolver().listings==0,"no disk enumeration below budget");
            CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);
            worker.execute(()->{entered.countDown();try{release.await(5,TimeUnit.SECONDS);}catch(InterruptedException ignored){Thread.currentThread().interrupt();}});
            try {
                waitFor(entered,"blocked worker");a=share(Intent.ACTION_SEND,"Hello\nWorld",null);
                check(!a.isFinishing()&&Toast.last==null,"no success on mere queue acceptance");
            } finally {release.countDown();}
            drain(l);check(a.isFinishing()&&Toast.last.contains("pending file save"),"share truthfully acknowledges RAM admission");
            a=share(Intent.ACTION_PROCESS_TEXT,"https://example.org/",null);drain(l);check(a.isFinishing()&&Toast.last.contains("pending file save"),"selection admitted");
            a=share(Intent.ACTION_PROCESS_TEXT,"duplicate",new Bundle());check(a.isFinishing()&&Toast.last.contains("interrupted"),"recreation does not resubmit");
            a=share(Intent.ACTION_SEND,"   ",null);check(a.isFinishing()&&Toast.last.contains("No text"),"blank rejected");
            char[] large=new char[8193];java.util.Arrays.fill(large,'x');a=share(Intent.ACTION_SEND,new String(large),null);check(a.isFinishing()&&Toast.last.contains("8192"),"oversized share rejected");
            check(lines(dir).isEmpty(),"share and selection use same RAM buffer");
            CountDownLatch saved=new CountDownLatch(1);l.save(error->{if(error==null)saved.countDown();});waitFor(saved,"explicit save");
            List<String> rows=lines(dir);check(rows.size()==4,"session, notification, share, selection");
            check(LogRecord.parse(rows.get(0)).kind.equals(LogRecord.SESSION),"one startup warning first");
            check(LogRecord.parse(rows.get(2)).body.equals("Hello\nWorld"),"share intact");
            check(LogRecord.parse(rows.get(3)).body.equals("https://example.org/"),"selection intact");
            // Fill the regular command queue while the worker is blocked; shutdown is reserved.
            CountDownLatch entered2=new CountDownLatch(1),release2=new CountDownLatch(1);
            worker.execute(()->{entered2.countDown();try{release2.await(5,TimeUnit.SECONDS);}catch(InterruptedException ignored){Thread.currentThread().interrupt();}});
            BroadcastReceiver.PendingResult shutdown;
            try {
                waitFor(entered2,"shutdown worker blocked");
                for(int i=0;i<512;i++) l.append(LogRecord.now(LogRecord.LAUNCH,"app","queued "+i,""));
                check(worker.getQueue().size()==512,"ordinary queue full");
                l.append(LogRecord.now(LogRecord.LAUNCH,"app","rejected",""));
                check(!l.error().isEmpty(),"queue overflow warned");
                shutdown=c.shutdown();check(worker.getQueue().size()==513,"shutdown reserved slot");
            } finally {release2.countDown();}
            check(shutdown.await(),"simulated shutdown saves all admitted entries");
            rows=lines(dir);check(rows.size()==516,"exact shutdown record count");
            for(int i=0;i<512;i++)check(LogRecord.parse(rows.get(i+4)).title.equals("queued "+i),"shutdown preserves input order");
            System.out.println("PASS: startup, native share admission, explicit save and shutdown with full queue: " + checks + " assertions.");
        } finally { worker.shutdown();worker.awaitTermination(5,TimeUnit.SECONDS);try(java.util.stream.Stream<Path> paths=Files.walk(dir)){for(Path path:paths.sorted(Comparator.reverseOrder()).collect(Collectors.toList()))Files.deleteIfExists(path);} }
    }
}
