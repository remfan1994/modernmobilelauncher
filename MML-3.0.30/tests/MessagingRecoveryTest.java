package vip.thatiam.mml3;

import android.app.Notification;
import android.app.Notification.MessagingStyle.Message;
import android.app.Person;
import android.os.Bundle;
import android.os.Parcelable;
import android.service.notification.StatusBarNotification;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Fault injection with host doubles, not Android parcel-decoding tests. */
public final class MessagingRecoveryTest {
    private static int checks, failures;
    private static void check(boolean ok, String why) {
        checks++;
        if (!ok) { failures++; System.out.println("FAIL: " + why); }
    }
    private static Person person(String name) { return new Person.Builder().setName(name).build(); }
    private static Parcelable message(CharSequence text, long time, Person sender) {
        return new Message(text, time, sender).fixtureBundle();
    }
    private static Notification notification() {
        Notification n = new Notification();
        n.extras.putCharSequence(Notification.EXTRA_TITLE, "Chat");
        n.extras.putCharSequence(Notification.EXTRA_TEXT, "Readable summary");
        n.extras.putParcelable(Notification.EXTRA_MESSAGING_PERSON, person("Known self"));
        return n;
    }
    private static LogRecord extract(Notification n) throws Exception {
        Method m = NotificationCapture.class.getDeclaredMethod("notificationRecord", StatusBarNotification.class, Notification.class);
        m.setAccessible(true);
        return (LogRecord)m.invoke(null, new StatusBarNotification("app", "key", 10L, n), n);
    }
    private static final class BrokenText implements CharSequence {
        public int length() { return 12; }
        public char charAt(int i) { if (i >= 3) throw new IllegalStateException("fixture read failure"); return 'x'; }
        public CharSequence subSequence(int a, int b) { throw new IllegalStateException("fixture read failure"); }
        public String toString() { throw new IllegalStateException("fixture read failure"); }
    }
    private static void incomplete(LogRecord row, String label) {
        check(row.body.startsWith("Readable summary"), label + ": summary retained");
        check(row.body.contains("[Message details incomplete]"), label + ": omission marked");
        check(row.notificationKey.isEmpty(), label + ": ambiguous action refused");
    }
    public static void main(String[] args) throws Exception {
        Parcelable oldest = message("older valid message", 1000, person("Alice"));
        Parcelable newest = message("newer valid message", 3000, person("Carol"));
        Parcelable broken = message(new BrokenText(), 2000, person("Broken sender"));
        Notification n = notification();
        n.extras.putParcelableArray(Notification.EXTRA_MESSAGES, new Parcelable[]{oldest, broken, newest});
        n.extras.putParcelableArray(Notification.EXTRA_HISTORIC_MESSAGES, new Parcelable[]{message("valid history", 500, person("Bob"))});
        LogRecord row = extract(n);
        incomplete(row, "broken current message");
        check(row.body.contains("older valid message"), "older current message survives rendering failure");
        check(row.body.contains("newer valid message"), "newer current message survives rendering failure");
        check(row.body.contains("valid history"), "separate history survives rendering failure");
        check(!row.body.contains("Broken sender") && !row.body.contains("1970-01-01T00:00:02Z"), "partially rendered message rolled back");
        check(row.body.indexOf("newer valid message") < row.body.indexOf("older valid message"), "current order remains newest first");

        // The host parser casts the fixture message field. A wrong type models
        // an exception propagated from the platform decoder for a single item.
        Bundle bad = new Bundle(); bad.putParcelable("message", new Bundle());
        n = notification();
        n.extras.putParcelableArray(Notification.EXTRA_MESSAGES, new Parcelable[]{oldest, bad, newest});
        row = extract(n);
        incomplete(row, "decoder exception");
        check(row.body.contains("older valid message") && row.body.contains("newer valid message"), "decoder exception does not discard neighboring messages");

        n = notification();
        n.extras.putParcelableArray(Notification.EXTRA_HISTORIC_MESSAGES, new Parcelable[]{oldest, broken, newest});
        row = extract(n);
        incomplete(row, "broken historic message");
        check(row.body.contains("older valid message") && row.body.contains("newer valid message"), "both valid historic messages retained");
        check(!row.body.contains("Broken sender"), "partial historic message rolled back");

        n = notification();
        n.extras.putParcelable(Notification.EXTRA_CONVERSATION_TITLE, new Bundle());
        n.extras.putParcelableArray(Notification.EXTRA_MESSAGES, new Parcelable[]{message("self message", 0, null)});
        row = extract(n);
        incomplete(row, "bad conversation title");
        check(row.body.contains("Known self: self message"), "independent self sender survives bad conversation title");

        n = notification();
        n.extras.putCharSequence(Notification.EXTRA_CONVERSATION_TITLE, new BrokenText());
        n.extras.putParcelableArray(Notification.EXTRA_MESSAGES, new Parcelable[]{newest});
        row = extract(n);
        incomplete(row, "broken conversation text");
        check(!row.body.contains("Conversation: "), "partial conversation heading rolled back");
        check(row.body.contains("newer valid message"), "valid message survives broken conversation text");

        n = notification();
        n.extras.putParcelableArray(Notification.EXTRA_MESSAGES, new Parcelable[]{broken});
        row = extract(n);
        incomplete(row, "all messages unreadable");
        check(!row.body.contains("Messages (newest first):"), "no empty message section after rollback");

        n = notification();
        char[] large = new char[LogRecord.MAX_BODY_CHARS * 2]; Arrays.fill(large, 'a');
        n.extras.putParcelableArray(Notification.EXTRA_MESSAGES, new Parcelable[]{oldest, message(new String(large), 3000, person("Carol"))});
        row = extract(n);
        check(row.body.length() <= LogRecord.MAX_BODY_CHARS && row.body.endsWith(" [truncated]") && row.notificationKey.isEmpty(), "existing bounded truncation preserved");
        String encoded = new String(row.bytes(), StandardCharsets.UTF_8);
        LogRecord decoded = LogRecord.parse(encoded.substring(0, encoded.length()-1));
        check(decoded != null && decoded.body.equals(row.body), "bounded output round-trips in original format");
        if (failures != 0) throw new AssertionError(failures + " failures in " + checks + " checks");
        System.out.println("PASS: isolated structured notification recovery: " + checks + " checks.");
    }
}
