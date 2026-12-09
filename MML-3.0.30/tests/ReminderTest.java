package vip.thatiam.mml3;

import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

public final class ReminderTest {
    private static int checks;
    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }
    public static void main(String[] args) throws Exception {
        Context c = new Context();
        NotificationManager manager = c.getSystemService(NotificationManager.class);
        ReminderReceiver receiver = new ReminderReceiver();
        String a = "content://com.android.externalstorage.documents/tree/primary%3ADocuments%2FMML/2026-11-25.log.txt:0";
        String b = "content://com.android.externalstorage.documents/tree/primary%3ADocuments%2FMML/2026-11-25.log.txt:123";
        PendingIntent first = ReminderReceiver.deleteAction(c, a);
        PendingIntent second = ReminderReceiver.deleteAction(c, b);
        check(first.flags == PendingIntent.FLAG_IMMUTABLE, "immutable broadcast");
        check(first.intent.getTargetClass() == ReminderReceiver.class, "explicit receiver");
        check(!first.intent.getData().toString().equals(second.intent.getData().toString()), "different rows use different PendingIntent identity data");
        check(first.intent.getData().getSchemeSpecificPart().equals(a), "tag roundtrip with percent signs and colon");
        check(second.intent.getData().getSchemeSpecificPart().equals(b), "second tag roundtrip");
        manager.add(a, ReminderReceiver.ID); manager.add(b, ReminderReceiver.ID); manager.add(a, 2);
        receiver.onReceive(c, null);
        receiver.onReceive(c, new Intent("wrong").setData(first.intent.getData()));
        receiver.onReceive(c, new Intent(first.intent.getAction()));
        receiver.onReceive(c, new Intent(first.intent.getAction()).setData(Uri.fromParts("wrong", a, null)));
        check(manager.contains(a, ReminderReceiver.ID) && manager.contains(b, ReminderReceiver.ID), "invalid actions ignored");
        manager.failCancel=true;
        receiver.onReceive(c, first.intent);
        check(receiver.pendingResult().await(), "receiver finished");
        check(manager.contains(a, ReminderReceiver.ID), "system failure does not crash or remove other reminders");
        manager.failCancel=false;
        receiver.onReceive(c, first.intent);
        check(receiver.pendingResult().await(), "receiver finished");
        check(!manager.contains(a, ReminderReceiver.ID), "first canceled");
        check(manager.contains(b, ReminderReceiver.ID), "second untouched");
        check(manager.contains(a, 2), "other notification ID untouched");
        receiver.onReceive(c, first.intent);
        check(receiver.pendingResult().await(), "receiver finished");
        check(manager.contains(b, ReminderReceiver.ID), "repeat action idempotent");
        receiver.onReceive(c, second.intent);
        check(receiver.pendingResult().await(), "receiver finished");
        check(!manager.contains(b, ReminderReceiver.ID), "second canceled separately");
        check(manager.contains(a, 2), "unrelated notification remains");
        System.out.println("PASS: reminder delete action, " + checks + " assertions (Android API doubles)");
    }
}
