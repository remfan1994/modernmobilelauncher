package vip.thatiam.mml3;

import android.app.Notification;
import android.app.Notification.MessagingStyle.Message;
import android.app.PendingIntent;
import android.app.Person;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Parcelable;
import android.service.notification.StatusBarNotification;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Notification payload fixtures; does not simulate Android parcel decoding. */
public final class MessagingCaptureTest {
    private static int checks, failures;
    private static void check(boolean ok,String why) { checks++; if(!ok){failures++;System.out.println("FAIL: "+why);} }
    private static Person person(String name) { return new Person.Builder().setName(name).build(); }
    private static Message message(String text,long time,String name) { return new Message(text,time,name==null?null:person(name)); }
    private static Notification notification(String summary) {
        Notification n=new Notification(); n.extras.putCharSequence(Notification.EXTRA_TITLE,"Chat"); n.extras.putCharSequence(Notification.EXTRA_TEXT,summary); return n;
    }
    private static void messages(Notification n,String key,Message... values) {
        Parcelable[] data=new Parcelable[values.length]; for(int i=0;i<data.length;i++)data[i]=values[i].fixtureBundle(); n.extras.putParcelableArray(key,data);
    }
    private static LogRecord extract(Notification n) throws Exception {
        Method m=NotificationCapture.class.getDeclaredMethod("notificationRecord",StatusBarNotification.class,Notification.class); m.setAccessible(true);
        return (LogRecord)m.invoke(null,new StatusBarNotification("app","key",10L,n),n);
    }
    private static String repeat(char c,int n) { char[] a=new char[n];Arrays.fill(a,c);return new String(a); }
    public static void main(String[] args) throws Exception {
        Notification plain=notification("original");
        check(extract(plain).body.equals("original"),"ordinary summary unchanged");
        Notification chat=notification("2 new messages");
        chat.extras.putCharSequence(Notification.EXTRA_CONVERSATION_TITLE,"Group name");
        chat.extras.putParcelable(Notification.EXTRA_MESSAGING_PERSON,person("Me"));
        messages(chat,Notification.EXTRA_MESSAGES,message("first\n\nline",1000,"Alice"),message("new reply",2000,null));
        messages(chat,Notification.EXTRA_HISTORIC_MESSAGES,message("old context",500,"Bob"));
        LogRecord row=extract(chat);
        check(row.body.startsWith("2 new messages"),"preserve summary");
        check(row.body.contains("Group name"),"conversation title retained");
        check(row.body.contains("Alice")&&row.body.contains("first\n\nline"),"sender and complete multiline message retained");
        check(row.body.contains("Me")&&row.body.contains("new reply"),"self sender retained");
        check(row.body.contains("1970-01-01T00:00:01Z")&&row.body.contains("1970-01-01T00:00:02Z"),"message timestamps retained");
        check(row.body.indexOf("new reply")>=0&&row.body.indexOf("new reply")<row.body.indexOf("first\n\nline"),"current messages newest first");
        check(row.body.contains("Earlier message context")&&row.body.contains("Bob")&&row.body.contains("old context"),"historic context labeled separately");
        check(row.body.indexOf("first\n\nline")<row.body.indexOf("old context"),"current messages take precedence over context");
        String line=new String(row.bytes(),StandardCharsets.UTF_8);LogRecord saved=LogRecord.parse(line.substring(0,line.length()-1));
        check(saved!=null&&saved.body.equals(row.body),"unchanged archive format round trips structured text");
        check(row.notificationKey.equals("key"),"complete plain-text message retains live action");
        Notification noSummary=notification(""); messages(noSummary,Notification.EXTRA_MESSAGES,message("payload only",3000,"Carol"));
        check(extract(noSummary).body.contains("payload only"),"message present without summary");
        Notification attachment=notification("photo");messages(attachment,Notification.EXTRA_MESSAGES,message("caption",0,"Dan").setData("image/png",Uri.parse("content://app/private")));
        LogRecord media=extract(attachment);
        check(media.body.contains("caption")&&media.body.contains("image/png"),"attachment type and fallback text retained");
        check(!media.body.contains("content://"),"attachment URI not exported");
        check(media.notificationKey.isEmpty(),"unrecorded media identity cannot authorize exact live action");
        Notification malformed=notification("still readable");malformed.extras.putParcelableArray(Notification.EXTRA_MESSAGES,new Parcelable[]{new Bundle(),message("valid",3,"Eve").fixtureBundle()});
        LogRecord partial=extract(malformed);
        check(partial.body.contains("still readable")&&partial.body.contains("valid"),"malformed bundle does not discard readable content");
        check(partial.body.contains("[Message details incomplete]")&&partial.notificationKey.isEmpty(),"partial decode marked and live action refused");
        Notification wrong=notification("fallback");wrong.extras.putCharSequence(Notification.EXTRA_MESSAGES,"bad type");
        check(extract(wrong).body.contains("fallback")&&extract(wrong).body.contains("[Message details incomplete]")&&extract(wrong).notificationKey.isEmpty(),"wrong type preserves summary and marks omission");
        Notification oversized=notification("summary");messages(oversized,Notification.EXTRA_MESSAGES,message(repeat('x',LogRecord.MAX_BODY_CHARS*3),3,"Eve"));
        LogRecord bounded=extract(oversized);
        check(bounded.body.length()<=LogRecord.MAX_BODY_CHARS&&bounded.body.endsWith(" [truncated]")&&bounded.notificationKey.isEmpty(),"oversized message obeys existing bound");
        Notification many=notification("many"); Message[] batch=new Message[40]; for(int i=0;i<batch.length;i++)batch[i]=message("item-"+i+";",i,"Eve");messages(many,Notification.EXTRA_MESSAGES,batch);
        LogRecord capped=extract(many);
        check(capped.body.contains("item-39;")&&!capped.body.contains("item-0;")&&capped.body.contains("[Message details incomplete]")&&capped.notificationKey.isEmpty(),"excessive arrays bounded, newest retained, omission marked");
        NotificationCapture capture=new NotificationCapture();Field active=NotificationCapture.class.getDeclaredField("active");active.setAccessible(true);active.set(null,capture);
        try {
            Notification before=notification("same summary");messages(before,Notification.EXTRA_MESSAGES,message("original",1000,"Alice"));
            Notification after=notification("same summary");messages(after,Notification.EXTRA_MESSAGES,message("changed",1000,"Alice"));
            PendingIntent action=PendingIntent.getBroadcast(capture,0,new Intent("tap"),PendingIntent.FLAG_IMMUTABLE);after.contentIntent=action;before.contentIntent=action;
            capture.activeNotifications=new StatusBarNotification[]{new StatusBarNotification("app","key",10L,after)};
            check(!NotificationCapture.open(extract(before))&&action.sends==0,"changed structured message with identical summary refuses original tap");
            capture.activeNotifications=new StatusBarNotification[]{new StatusBarNotification("app","key",10L,before)};
            int count=action.sends;check(NotificationCapture.open(extract(before))&&action.sends==count+1,"same complete structured payload still permits action");
        } finally {active.set(null,null);}
        if(failures!=0)throw new AssertionError(failures+" failures in "+checks+" checks");
        System.out.println("PASS: MessagingStyle bounded capture, fallback and action matching: "+checks+" checks.");
    }
}
