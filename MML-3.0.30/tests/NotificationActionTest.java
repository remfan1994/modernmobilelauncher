package vip.thatiam.mml3;
import android.app.Notification;
import android.app.PendingIntent;
import android.content.Intent;
import android.net.Uri;
import android.service.notification.StatusBarNotification;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Comparator;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
public final class NotificationActionTest {
    private static int checks;
    private static void check(boolean ok, String what) { checks++; if (!ok) throw new AssertionError(what); }
    public static void main(String[] args) throws Exception {
        Path directory = Files.createTempDirectory("mml3-notification-action");
        NotificationCapture capture = new NotificationCapture();
        Logger logger = Logger.get(capture);
        Field w = Logger.class.getDeclaredField("worker"); w.setAccessible(true);
        ThreadPoolExecutor worker = (ThreadPoolExecutor)w.get(logger);
        try {
            logger.prefs.edit().putString("folder", Uri.forPath("/tree/"+directory.toAbsolutePath()).toString()).apply();
            capture.onListenerConnected();
            Notification n = new Notification();
            n.extras.putCharSequence(Notification.EXTRA_TITLE,"Title");
            n.extras.putCharSequence(Notification.EXTRA_TEXT,"Body");
            PendingIntent original = PendingIntent.getBroadcast(capture,0,new Intent("original"),PendingIntent.FLAG_IMMUTABLE);
            n.contentIntent = original;
            StatusBarNotification posted = new StatusBarNotification("app","key-unique-not-saved",100L,n);
            capture.activeNotifications = new StatusBarNotification[]{posted};
            capture.onNotificationPosted(posted);
            CountDownLatch done = new CountDownLatch(1);
            AtomicReference<LogStore.Page> page = new AtomicReference<>();
            logger.page(true,(p,error)->{ if(error==null) { page.set(p); done.countDown(); } });
            check(done.await(5,TimeUnit.SECONDS),"capture admitted");
            LogRecord row = page.get().rows.get(0).record;
            check(row.notificationKey.equals("key-unique-not-saved") && row.notificationPostTime==100L,"captured live identity");
            check(row.title.equals("Title") && row.body.equals("Body"),"capture text preserved");
            check(capture.lookups==0 && original.sends==0,"capture performs no lookups or actions");
            String saved = new String(row.bytes(), StandardCharsets.UTF_8);
            check(!saved.contains(row.notificationKey) && LogRecord.parse(saved.trim()).notificationKey.isEmpty(),"identity never serialized");
            check(LogStore.memoryCost(row)-LogStore.memoryCost(LogRecord.parse(saved.trim()))==2L*row.notificationKey.length(),"identity included in byte budget");
            check(NotificationCapture.open(row) && original.sends==1 && capture.lookups==1,"one explicit tap sends original action");
            check(Arrays.equals(capture.lastKeys,new String[]{row.notificationKey}),"keyed lookup, not all notifications");
            Notification replacement = new Notification();
            PendingIntent other = PendingIntent.getBroadcast(capture,0,new Intent("other"),PendingIntent.FLAG_IMMUTABLE);
            replacement.contentIntent=other;
            capture.activeNotifications = new StatusBarNotification[]{new StatusBarNotification("app",row.notificationKey,101L,replacement)};
            check(!NotificationCapture.open(row) && other.sends==0,"same key, newer post rejected");
            capture.activeNotifications = new StatusBarNotification[]{new StatusBarNotification("other",row.notificationKey,100L,replacement)};
            check(!NotificationCapture.open(row) && other.sends==0,"different package rejected");
            capture.activeNotifications = new StatusBarNotification[]{new StatusBarNotification("app",row.notificationKey,100L,replacement)};
            check(!NotificationCapture.open(row) && other.sends==0,"changed text with same key, package and post time refused");
            capture.activeNotifications = new StatusBarNotification[0];
            check(!NotificationCapture.open(row),"removed notification refused");
            capture.activeNotifications = new StatusBarNotification[]{posted};
            original.canceled=true;
            check(!NotificationCapture.open(row) && original.sends==1,"canceled action safely refused");
            original.canceled=false; n.contentIntent=null;
            check(!NotificationCapture.open(row),"missing content action refused");
            n.contentIntent=original;
            capture.onListenerDisconnected();
            int lookups=capture.lookups;
            check(!NotificationCapture.open(row) && capture.lookups==lookups,"disconnected listener performs no lookup");
            capture.onListenerConnected(); capture.onDestroy();
            check(!NotificationCapture.open(row),"destroyed listener not retained");
            check(LogRecord.notification("app","t","b",new String(new char[4097]),100L).notificationKey.isEmpty(),"oversized keys not retained or truncated to other identities");
            // A dismissed, canceled, changed or disconnected notification
            // falls back only after the exact live action has failed.
            java.util.concurrent.atomic.AtomicInteger launches = new java.util.concurrent.atomic.AtomicInteger();
            java.util.function.BooleanSupplier fallback = () -> { launches.incrementAndGet(); return true; };
            capture.onListenerConnected();
            capture.activeNotifications = new StatusBarNotification[]{posted};
            check(NotificationCapture.openOrLaunch(row, fallback) && original.sends==2 && launches.get()==0,"live original wins; no double launch");
            capture.activeNotifications = new StatusBarNotification[0];
            check(NotificationCapture.openOrLaunch(row, fallback) && launches.get()==1,"dismissed notification launches saved app");
            capture.activeNotifications = new StatusBarNotification[]{posted}; original.canceled=true;
            check(NotificationCapture.openOrLaunch(row, fallback) && launches.get()==2,"canceled action launches saved app");
            original.canceled=false;
            capture.activeNotifications = new StatusBarNotification[]{new StatusBarNotification("app",row.notificationKey,101L,replacement)};
            check(NotificationCapture.openOrLaunch(row, fallback) && launches.get()==3 && other.sends==0,"replacement never executed, app fallback used");
            capture.onListenerDisconnected();
            check(NotificationCapture.openOrLaunch(row, fallback) && launches.get()==4,"disconnected listener permits package fallback");
            check(NotificationCapture.openOrLaunch(LogRecord.notification("app","t","b","",100L), fallback) && launches.get()==5,"bounded or missing identity still permits package fallback");
            check(!NotificationCapture.openOrLaunch(row, () -> false),"unlaunchable app stays in viewer");
            check(!NotificationCapture.openOrLaunch(LogRecord.notification("","t","b","",100L),fallback) && launches.get()==5,"no package, no fallback");
            check(!NotificationCapture.openOrLaunch(LogRecord.sessionStart(),fallback) && launches.get()==5,"non-notification not dispatched");
            capture.onListenerConnected();
            Notification call = new Notification();
            call.extras.putCharSequence(Notification.EXTRA_TITLE, "Call in progress");
            for (int i = 0; i < 120; i++) {
                call.extras.putCharSequence(Notification.EXTRA_TEXT, String.format(java.util.Locale.ROOT,
                        "Alice %d:%02d", i / 60, i % 60));
                capture.onNotificationPosted(new StatusBarNotification("dialer", "call", i, call));
            }
            call.extras.putCharSequence(Notification.EXTRA_TEXT, "Bob 0:00");
            StatusBarNotification changed = new StatusBarNotification("dialer", "call", 120, call);
            capture.onNotificationPosted(changed);
            capture.onNotificationRemoved(changed);
            capture.onNotificationPosted(changed);
            capture.onNotificationPosted(changed);
            CountDownLatch counted = new CountDownLatch(1);
            logger.page(true, (p,error) -> { page.set(p); counted.countDown(); });
            check(counted.await(5,TimeUnit.SECONDS), "call events drained");
            long alice = page.get().rows.stream().filter(r -> r.record.body.startsWith("Alice ")).count();
            long bob = page.get().rows.stream().filter(r -> r.record.body.startsWith("Bob ")).count();
            check(alice == 1 && bob == 2, "one row for 120 ticks, changed caller and reused key logged");
            System.out.println("PASS: on-demand notification action, identity, bounded memory and disconnect handling: "+checks+" assertions (host doubles).");
        } finally {
            capture.onDestroy(); worker.shutdown(); worker.awaitTermination(5,TimeUnit.SECONDS);
            try(java.util.stream.Stream<Path> paths=Files.walk(directory)) { for(Path p:paths.sorted(Comparator.reverseOrder()).collect(java.util.stream.Collectors.toList())) Files.deleteIfExists(p); }
        }
    }
}
