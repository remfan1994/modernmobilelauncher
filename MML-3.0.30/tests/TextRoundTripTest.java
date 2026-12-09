package vip.thatiam.mml3;

import android.app.Notification;
import android.app.PendingIntent;
import android.content.Intent;
import android.service.notification.StatusBarNotification;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** The live log and existing five-field archive must describe the same text. */
public final class TextRoundTripTest {
    private static int checks, failures;
    private static void check(boolean ok, String why) {
        checks++;
        if (!ok) { failures++; System.out.println("FAIL: " + why); }
    }
    private static final String TIME="2026-11-28T12:00:00-08:00";
    private static LogRecord roundTrip(LogRecord r) {
        String encoded = new String(r.bytes(), StandardCharsets.UTF_8);
        return LogRecord.parse(encoded.substring(0,encoded.length()-1));
    }
    private static void record(String title, String body, String expectedTitle, String expectedBody) {
        LogRecord r=LogRecord.notification("app",title,body,"key",1L);
        LogRecord saved=roundTrip(r);
        check(r.title.equals(expectedTitle) && r.body.equals(expectedBody),"live text matches representable text");
        check(saved!=null && r.title.equals(saved.title) && r.body.equals(saved.body),"live text equals saved text");
        check(saved!=null && Arrays.equals(r.bytes(),saved.bytes()),"canonical bytes round-trip");
        boolean unchanged=title.equals(expectedTitle) && body.equals(expectedBody);
        check(r.notificationKey.isEmpty()!=unchanged,"tap identity retained only for unaltered notification text");
    }
    private static boolean rejected(String action, String text) {
        try {
            ShareActivity.recordFrom(new Intent(action).setType("text/plain").putExtra(
                    Intent.ACTION_SEND.equals(action)?Intent.EXTRA_TEXT:Intent.EXTRA_PROCESS_TEXT,text));
            return false;
        } catch(IllegalArgumentException e) { return true; }
    }
    private static void action() throws Exception {
        NotificationCapture capture = new NotificationCapture();
        Field field=NotificationCapture.class.getDeclaredField("active"); field.setAccessible(true);
        field.set(null,capture);
        try {
            PendingIntent other=PendingIntent.getBroadcast(capture,0,new Intent("replacement"),PendingIntent.FLAG_IMMUTABLE);
            Notification replacement=new Notification();
            replacement.extras.putCharSequence(Notification.EXTRA_TITLE,"Title");
            replacement.extras.putCharSequence(Notification.EXTRA_TEXT,"a\u0000b");
            replacement.contentIntent=other;
            capture.activeNotifications=new StatusBarNotification[]{new StatusBarNotification("app","k",10L,replacement)};
            LogRecord exact=LogRecord.notification("app","Title","a b","k",10L);
            check(!NotificationCapture.open(exact) && other.sends==0,"altered replacement cannot activate action of complete original");
            LogRecord altered=LogRecord.notification("app","Title","a\u0000b","k",10L);
            int before=capture.lookups, sends=other.sends;
            check(!NotificationCapture.open(altered) && capture.lookups==before && other.sends==sends,"altered original has no live action lookup");
            replacement.extras.putCharSequence(Notification.EXTRA_TEXT,"a b");
            sends=other.sends;
            check(NotificationCapture.open(exact) && other.sends==sends+1,"ordinary exact matching tap still works");
        } finally { field.set(null,null); }
    }
    public static void main(String[] args) throws Exception {
        record("Normal", "Arabic \u0633\u0644\u0627\u0645 emoji \ud83d\ude00\t\n\r\\", "Normal", "Arabic \u0633\u0644\u0627\u0645 emoji \ud83d\ude00\t\n\r\\");
        record("A\u0000B", "A\u001bB\u007fC\u0085D", "A B", "A B C D");
        record("A\ud800B", "A\udc00B\ud83d\ude00C\ud800", "A?B", "A?B\ud83d\ude00C?");
        record("\ud800\ud83d\ude00", "\udc00\ud800", "?\ud83d\ude00", "??");
        LogRecord pkg=new LogRecord(TIME,LogRecord.LAUNCH,"app\u0000test","Title","");
        check(pkg.pkg.equals("app test") && roundTrip(pkg).pkg.equals(pkg.pkg),"package field round-trips");
        for(String mode:new String[]{Intent.ACTION_SEND,Intent.ACTION_PROCESS_TEXT}) {
            check(rejected(mode,"hello\u0000world"),"shared control text rejected rather than silently changed");
            check(rejected(mode,"hello\ud800world"),"shared malformed UTF-16 rejected rather than silently changed");
            String good="hello\n\t\r\\ \ud83d\ude00";
            LogRecord r=ShareActivity.recordFrom(new Intent(mode).setType("text/plain").putExtra(
                    Intent.ACTION_SEND.equals(mode)?Intent.EXTRA_TEXT:Intent.EXTRA_PROCESS_TEXT,good));
            check(r.body.equals(good) && roundTrip(r).body.equals(good),"ordinary shared text remains exact");
        }
        action();
        if(failures!=0) throw new AssertionError(failures+" failures in "+checks+" checks");
        System.out.println("PASS: live/archive text consistency and share/action safety: "+checks+" checks.");
    }
}
