package vip.thatiam.mml3;

import android.app.Notification;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.service.notification.StatusBarNotification;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.stream.Collectors;

/** Preserve multiline content, action identity and exact archive field bounds. */
public final class MultilineRegressionTest {
    private static int checks, failures;
    private static void check(boolean ok, String why) {
        checks++;
        if (!ok) { failures++; System.out.println("FAIL: " + why); }
    }
    private static final String TIME = "2026-11-28T12:00:00-08:00";
    private static String repeat(char c, int n) { char[] a = new char[n]; Arrays.fill(a,c); return new String(a); }
    private static final Method EXTRACT;
    static {
        try { EXTRACT=NotificationCapture.class.getDeclaredMethod("notificationRecord",StatusBarNotification.class,Notification.class); EXTRACT.setAccessible(true); }
        catch (Exception e) { throw new AssertionError(e); }
    }
    private static Notification lines(CharSequence... values) {
        Notification n=new Notification(); n.extras.putCharSequence(Notification.EXTRA_TITLE,"Title");
        n.extras.putCharSequenceArray(Notification.EXTRA_TEXT_LINES,values); return n;
    }
    private static LogRecord extract(Notification n) throws Exception {
        return (LogRecord) EXTRACT.invoke(null,new StatusBarNotification("app","key",10L,n),n);
    }
    private static void checkLines(String expected, CharSequence... values) throws Exception {
        LogRecord r=extract(lines(values));
        check(r.body.equals(expected),"preserve exact multiline separators, including blank lines");
        String line=new String(r.bytes(),StandardCharsets.UTF_8);
        LogRecord saved=LogRecord.parse(line.substring(0,line.length()-1));
        check(saved!=null && saved.body.equals(expected),"multiline archive matches original content");
        check(r.notificationKey.equals("key"),"untruncated multiline retains action identity");
    }
    private static void multiline() throws Exception {
        checkLines("\nhello", "", "hello");
        checkLines("\n\nhello\n", "", "", "hello", "");
        checkLines("\n", "", "");
        checkLines("one\n\ntwo", "one", "", null, "two");
        checkLines("one\ntwo", "one", null, "two");
        checkLines("", (CharSequence)null);
        Notification n=lines("ignored"); n.extras.putCharSequence(Notification.EXTRA_TEXT,"ordinary");
        check(extract(n).body.equals("ordinary"),"ordinary text still takes precedence over lines");
        n.extras.putCharSequence(Notification.EXTRA_BIG_TEXT,"expanded");
        check(extract(n).body.equals("expanded"),"expanded text still takes precedence");
        String max=repeat('x',LogRecord.MAX_BODY_CHARS);
        check(extract(lines(max)).body.equals(max),"exact limit accepted");
        LogRecord over=extract(lines(max,""));
        check(over.body.endsWith(" [truncated]") && over.notificationKey.isEmpty(),"trailing separator exceeding bound disables identity");
        CharSequence[] empty=new CharSequence[LogRecord.MAX_BODY_CHARS+2]; Arrays.fill(empty,"");
        LogRecord blank=extract(lines(empty));
        check(blank.body.endsWith(" [truncated]") && blank.notificationKey.isEmpty(),"long blank-line array obeys same bound");
        NotificationCapture capture=new NotificationCapture();
        Field active=NotificationCapture.class.getDeclaredField("active"); active.setAccessible(true); active.set(null,capture);
        try {
            LogRecord original=extract(lines("","hello"));
            Notification changed=lines("hello");
            PendingIntent action=PendingIntent.getBroadcast(capture,0,new Intent("replacement"),PendingIntent.FLAG_IMMUTABLE);
            changed.contentIntent=action;
            capture.activeNotifications=new StatusBarNotification[]{new StatusBarNotification("app","key",10L,changed)};
            check(!NotificationCapture.open(original) && action.sends==0,"missing leading blank line must not identify original action");
            Notification exact=lines("","hello"); exact.contentIntent=action;
            capture.activeNotifications=new StatusBarNotification[]{new StatusBarNotification("app","key",10L,exact)};
            int before=action.sends;
            check(NotificationCapture.open(original) && action.sends==before+1,"exact multiline content can still activate live action");
        } finally { active.set(null,null); }
    }
    private static String raw(String pkg,String title,String body) { return TIME+"\tNOTIFICATION\t"+pkg+"\t"+title+"\t"+body; }
    private static void archive(Path dir) throws Exception {
        String p=repeat('p',512), t=repeat('t',LogRecord.MAX_TITLE_CHARS), b=repeat('b',LogRecord.MAX_BODY_CHARS);
        LogRecord exact=LogRecord.parse(raw(p,t,b));
        check(exact!=null && exact.pkg.equals(p) && exact.title.equals(t) && exact.body.equals(b),"exact field bounds remain valid");
        check(LogRecord.parse(raw(p+"p",t,b))==null,"overlong package rejected rather than truncated");
        check(LogRecord.parse(raw(p,t+"t",b))==null,"overlong title rejected rather than truncated");
        check(LogRecord.parse(raw(p,t,b+"b"))==null,"overlong body rejected rather than truncated");
        check(LogRecord.parse(raw(p,t,"x\ud800y"))==null,"invalid UTF-16 rejected rather than normalized");
        StringBuilder escaped=new StringBuilder(); for(int i=0;i<LogRecord.MAX_BODY_CHARS;i++)escaped.append("\\n");
        LogRecord decoded=LogRecord.parse(raw(p,t,escaped.toString()));
        check(decoded!=null && decoded.body.equals(repeat('\n',LogRecord.MAX_BODY_CHARS)),"field bounds checked after unescaping");
        check(LogRecord.parse(raw(p,t,escaped+"\\n"))==null,"escaped body exceeding decoded limit rejected");
        String older=Retention.fileName("MML3-session-2020-01-01_00-00-00.000Z",1), newer=Retention.fileName("MML3-session-2021-01-01_00-00-00.000Z",1);
        byte[] good=(raw("app","title","body")+"\n").getBytes(StandardCharsets.UTF_8);
        byte[] bad=(raw("app","title",b+"b")+"\n").getBytes(StandardCharsets.UTF_8);
        Files.write(dir.resolve(older),good); Files.write(dir.resolve(newer),bad);
        LogStore store=new LogStore(new Context());
        store.applyLimits(Uri.forPath("/tree/"+dir.toAbsolutePath()).toString(),new Retention.Limits(64,64,0));
        store.refreshPreviousFile();
        check(store.page(false).previousFile.equals(older),"invalid overlong archive does not hide valid earlier file");
        check(Arrays.equals(Files.readAllBytes(dir.resolve(newer)),bad),"invalid archive left untouched");
        Files.delete(dir.resolve(older)); store.refreshPreviousFile();
        check(store.page(false).previousFile.isEmpty(),"no archive reference for only invalid records");
        check(android.os.ParcelFileDescriptor.openCount()==0 && android.database.Cursor.openCount()==0,"handles closed");
    }
    public static void main(String[] args) throws Exception {
        Path root=Files.createTempDirectory("mml-multiline-regression");
        try {
            multiline(); archive(root);
            if(failures!=0) throw new AssertionError(failures+" failures in "+checks+" checks");
            System.out.println("PASS: multiline capture, action identity and exact archive parsing: "+checks+" checks.");
        } finally {
            try(java.util.stream.Stream<Path> p=Files.walk(root)) {
                for(Path file:p.sorted(Comparator.reverseOrder()).collect(Collectors.toList())) Files.deleteIfExists(file);
            }
        }
    }
}
