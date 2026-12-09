package vip.thatiam.mml3;

import android.app.Notification;
import android.app.PendingIntent;
import android.content.Intent;
import android.net.Uri;
import android.service.notification.StatusBarNotification;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** The saved prefix of a truncated notification is not an action identity. */
public final class TruncatedActionTest {
    private static int checks, failures;
    private static boolean baseline;
    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) { failures++; if (!baseline) throw new AssertionError(what); System.out.println("  BASELINE FAIL: " + what); }
    }
    private static LogRecord capture(NotificationCapture service, Logger logger, Notification n, String key) throws Exception {
        service.onNotificationPosted(new StatusBarNotification("app",key,100L,n));
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<LogRecord> result = new AtomicReference<>();
        logger.page(true,(page,error)->{ if(error==null && !page.rows.isEmpty()) result.set(page.rows.get(0).record); latch.countDown(); });
        if (!latch.await(5,TimeUnit.SECONDS) || result.get()==null) throw new AssertionError("capture failed");
        return result.get();
    }
    private static Notification notification(String title,String body,PendingIntent action) {
        Notification n=new Notification(); n.extras.putCharSequence(Notification.EXTRA_TITLE,title);
        n.extras.putCharSequence(Notification.EXTRA_TEXT,body); n.contentIntent=action; return n;
    }
    public static void main(String[] args) throws Exception {
        baseline=args.length>0 && args[0].equals("baseline");
        Path dir=Files.createTempDirectory("mml-truncated-action");
        NotificationCapture service=new NotificationCapture(); Logger logger=Logger.get(service);
        Field field=Logger.class.getDeclaredField("worker"); field.setAccessible(true);
        ThreadPoolExecutor worker=(ThreadPoolExecutor)field.get(logger);
        try {
            logger.prefs.edit().putString("folder",Uri.forPath("/tree/"+dir.toAbsolutePath()).toString()).apply(); service.onListenerConnected();
            char[] chars=new char[8192]; Arrays.fill(chars,'a'); String prefix=new String(chars);
            PendingIntent first=PendingIntent.getBroadcast(service,0,new Intent("first"),PendingIntent.FLAG_IMMUTABLE);
            PendingIntent replacement=PendingIntent.getBroadcast(service,0,new Intent("replacement"),PendingIntent.FLAG_IMMUTABLE);
            Notification a=notification("Title",prefix+" A",first), b=notification("Title",prefix+" B",replacement);
            LogRecord saved=capture(service,logger,a,"long-body");
            check(saved.body.endsWith(" [truncated]"),"long notification remains logged as bounded text");
            service.activeNotifications=new StatusBarNotification[]{new StatusBarNotification("app","long-body",100L,b)};
            int lookups=service.lookups;
            check(!NotificationCapture.open(saved) && replacement.sends==0,"different long body with same retained prefix cannot launch replacement action");
            check(service.lookups==lookups,"unverifiable capture does not query active notifications");
            // An originally complete string can equal the display prefix of a newly truncated notification.
            Notification complete=notification("Title",saved.body,first);
            LogRecord exact=capture(service,logger,complete,"complete-prefix");
            service.activeNotifications=new StatusBarNotification[]{new StatusBarNotification("app","complete-prefix",100L,b)};
            int prior=replacement.sends;
            check(!NotificationCapture.open(exact) && replacement.sends==prior,"truncated replacement cannot match a formerly complete string");
            Notification title=notification(prefix,"Body",first);
            LogRecord titleRow=capture(service,logger,title,"long-title");
            check(titleRow.title.endsWith(" [truncated]") && titleRow.notificationKey.isEmpty(),"long title logged but no unverifiable action identity retained");
            Notification normal=notification("Normal","Body",first);
            LogRecord normalRow=capture(service,logger,normal,"normal");
            service.activeNotifications=new StatusBarNotification[]{new StatusBarNotification("app","normal",100L,normal)};
            check(NotificationCapture.open(normalRow) && first.sends==1,"complete ordinary notification still activates original action");
            Notification boundary=notification("Title",prefix,first);
            LogRecord boundaryRow=capture(service,logger,boundary,"boundary");
            service.activeNotifications=new StatusBarNotification[]{new StatusBarNotification("app","boundary",100L,boundary)};
            check(boundaryRow.body.length()==8192 && NotificationCapture.open(boundaryRow) && first.sends==2,"complete text exactly at limit retains its action");
            Notification lines=notification("Lines","",first);
            lines.extras.putCharSequenceArray(Notification.EXTRA_TEXT_LINES,new CharSequence[]{prefix,"tail"});
            LogRecord linesRow=capture(service,logger,lines,"long-lines");
            check(linesRow.body.endsWith(" [truncated]") && linesRow.notificationKey.isEmpty(),"truncation in combined inbox lines also withholds action");
            Notification malformed=notification("Title","",first);
            malformed.extras.putCharSequence(Notification.EXTRA_TEXT,new CharSequence() {
                public int length() { throw new IllegalStateException("malformed extras"); }
                public char charAt(int i) { throw new IllegalStateException("malformed extras"); }
                public CharSequence subSequence(int a,int b) { throw new IllegalStateException("malformed extras"); }
            });
            LogRecord unavailable=capture(service,logger,malformed,"malformed");
            check(unavailable.body.equals("[Text unavailable]") && unavailable.notificationKey.isEmpty(),"malformed notification logged without an unverifiable action");
            System.out.println((baseline?"BASELINE: "+failures+" failures in ":"PASS: truncated notification action safety: ")+checks+" checks.");
        } finally {
            service.onDestroy(); worker.shutdown(); worker.awaitTermination(5,TimeUnit.SECONDS);
            try(java.util.stream.Stream<Path> p=Files.walk(dir)){for(Path f:p.sorted(Comparator.reverseOrder()).collect(java.util.stream.Collectors.toList()))Files.deleteIfExists(f);}
        }
    }
}
