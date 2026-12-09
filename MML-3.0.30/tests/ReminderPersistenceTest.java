package vip.thatiam.mml3;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.service.notification.StatusBarNotification;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/** The runner starts a new JVM for each stage. Only the private directory survives. */
public final class ReminderPersistenceTest {
    private static final String BODY = "Dentist, December 18 at 10:30\nBring insurance card.";
    private static final LogStore.Row APPOINTMENT = new LogStore.Row("november", 1,
            new LogRecord("2026-11-10T09:00:00Z", LogRecord.SHARED, "", "Appointment", BODY));
    private static final String LEGACY = "previous-session:2";
    private static final int ID = ReminderReceiver.ID;
    private static int checks;

    private static void check(boolean value, String label) {
        checks++;
        if (!value) throw new AssertionError(label);
    }
    private static Notification card(NotificationManager manager, String tag) {
        for (StatusBarNotification n : manager.getActiveNotifications())
            if (tag.equals(n.getTag()) && n.getId() == ID) return n.getNotification();
        throw new AssertionError("Missing card " + tag);
    }
    private static void broadcast(Context c, Intent i) throws Exception {
        ReminderReceiver receiver = new ReminderReceiver();
        receiver.onReceive(c, i);
        check(receiver.pendingResult().await(), "receiver finished");
    }
    private static void originalSession(Context c, Reminders pins, NotificationManager manager) throws Exception {
        // This is what 3.0.29 left in the shade. Import the expanded text and the old tag.
        Notification legacy = new Notification.Builder(c, "reminders").setContentTitle("Earlier pin")
                .setContentText("preview").setStyle(new Notification.BigTextStyle().bigText("whole earlier pin"))
                .setWhen(123456L).build();
        manager.notify(LEGACY, ID, legacy);
        manager.notify("different-channel", ID, new Notification.Builder(c, "other").build());
        manager.add("different-id", 2);
        broadcast(c, new Intent(Intent.ACTION_MY_PACKAGE_REPLACED));
        check(pins.contains(LEGACY), "upgrade imported visible 3.0.29 reminder");
        check(!pins.contains("different-channel") && !pins.contains("different-id"), "only MML reminders imported");
        check(manager.posts == 3, "upgrade left surviving notifications in place");
        check(pins.pin(APPOINTMENT), "November entry sent to shade");
        check(BODY.contentEquals(card(manager, APPOINTMENT.tag()).extras.getCharSequence(Notification.EXTRA_BIG_TEXT)),
                "full appointment text posted");
        check(pins.contains(APPOINTMENT.tag()), "selection stored before returning");
    }
    private static void newSession(Context c, Reminders pins, NotificationManager manager) throws Exception {
        check(manager.getActiveNotifications().length == 0, "new process starts with an empty shade");
        manager.failTag = LEGACY;
        try { pins.restore(); throw new AssertionError("expected individual post failure"); }
        catch (IllegalStateException expected) { }
        check(manager.contains(APPOINTMENT.tag(), ID), "one failed card cannot block a later appointment");
        manager.failTag = null;
        broadcast(c, new Intent(Intent.ACTION_BOOT_COMPLETED));
        check(manager.getActiveNotifications().length == 2, "both pins restored without any live log");
        Notification appointment = card(manager, APPOINTMENT.tag());
        check("Appointment".contentEquals(appointment.extras.getCharSequence(Notification.EXTRA_TITLE))
                && BODY.contentEquals(appointment.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)),
                "November pin restored with its December appointment");
        Notification earlier = card(manager, LEGACY);
        check(earlier.when == 123456L
                && "whole earlier pin".contentEquals(earlier.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)),
                "old expanded text and original timestamp retained");
        pins.restore();
        check(manager.posts == 2, "reopening did not repost existing pins");
        broadcast(c, ReminderReceiver.deleteAction(c, LEGACY).intent);
        check(!pins.contains(LEGACY) && !manager.contains(LEGACY, ID), "shade Delete forgets exactly one");
        check(pins.contains(APPOINTMENT.tag()), "appointment survived another card's Delete");

        manager.cancel(APPOINTMENT.tag(), ID);
        manager.enabled = false;
        pins.restore();
        check(pins.contains(APPOINTMENT.tag()) && !manager.contains(APPOINTMENT.tag(), ID), "disabled permission retains pin");
        manager.enabled = true;
        manager.getNotificationChannel("reminders").importance = NotificationManager.IMPORTANCE_NONE;
        pins.restore();
        check(pins.contains(APPOINTMENT.tag()) && !manager.contains(APPOINTMENT.tag(), ID), "blocked channel retains pin");
        manager.getNotificationChannel("reminders").importance = NotificationManager.IMPORTANCE_LOW;
        pins.restore();
        check(manager.contains(APPOINTMENT.tag(), ID), "re-enabled channel restores pin");
        check(appointment.when == card(manager, APPOINTMENT.tag()).when, "restoring preserves original posting time");
    }
    private static void removeAndClear(Context c, Reminders pins, NotificationManager manager) throws Exception {
        pins.restore();
        check(manager.contains(APPOINTMENT.tag(), ID) && !manager.contains(LEGACY, ID), "only remaining pin restored");
        manager.failCancel = true;
        try { pins.remove(APPOINTMENT.tag()); throw new AssertionError("expected cancel failure"); }
        catch (IllegalStateException expected) { }
        check(!pins.contains(APPOINTMENT.tag()), "Unnotify is durable even when Android cancellation fails");
        manager.failCancel = false;
        pins.restore();
        check(!manager.contains(APPOINTMENT.tag(), ID), "stale visible card removed on retry");

        manager.failPost = true;
        try { pins.pin(APPOINTMENT); throw new AssertionError("expected post failure"); }
        catch (IllegalStateException expected) { }
        check(pins.contains(APPOINTMENT.tag()), "post failure leaves durable intent to restore");
        manager.failPost = false;
        pins.restore();
        check(manager.contains(APPOINTMENT.tag(), ID), "post failure recovered");
        Path directory = c.getFilesDir().toPath();
        // The worker cannot open the temporary output as a regular file.
        Files.createDirectory(directory.resolve("reminders-v1.tmp"));
        try { pins.clear(); throw new AssertionError("expected file write failure"); }
        catch (IOException expected) { }
        check(pins.contains(APPOINTMENT.tag()) && manager.contains(APPOINTMENT.tag(), ID), "failed save preserved old state");
        Path file = directory.resolve("reminders-v1");
        byte[] intact = Files.readAllBytes(file);
        Files.write(file, Arrays.copyOf(intact, 5));
        try { pins.restore(); throw new AssertionError("expected incomplete read failure"); }
        catch (IOException expected) { }
        check(manager.contains(APPOINTMENT.tag(), ID) && Files.size(file) == 5, "failed read did not cancel or rewrite");
        Files.write(file, intact);
        LogStore.Row second = new LogStore.Row("december", 1, APPOINTMENT.record);
        manager.enabled = false;
        check(!pins.pin(second) && pins.contains(second.tag()), "new pin saved when posting disabled");
        manager.enabled = true;
        pins.restore();
        check(manager.getActiveNotifications().length == 2, "same content and sequence in different sessions remain distinct");
        manager.notify("different-channel", ID, new Notification.Builder(c, "other").build());
        manager.add("different-id", 2);
        pins.clear();
        check(!pins.contains(APPOINTMENT.tag()) && !pins.contains(second.tag()), "clear forgets both pins");
        check(manager.getActiveNotifications().length == 2 && manager.contains("different-channel", ID)
                && manager.contains("different-id", 2), "clear spared unrelated cards");
    }

    public static void main(String[] args) throws Exception {
        Context context = new Context(new File(args[1]));
        Reminders pins = new Reminders(context);
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        switch (args[0]) {
            case "november": originalSession(context, pins, manager); break;
            case "december": newSession(context, pins, manager); break;
            case "remove": removeAndClear(context, pins, manager); break;
            case "reopen":
                broadcast(context, new Intent(Intent.ACTION_BOOT_COMPLETED));
                check(manager.posts == 0 && !pins.contains(APPOINTMENT.tag()) && !pins.contains(LEGACY),
                        "deleted and cleared reminders stay gone after restart");
                break;
            default: throw new AssertionError(args[0]);
        }
        System.out.println("PASS: reminder persistence, " + args[0] + " (" + checks + " checks, fresh JVM)");
    }
}
