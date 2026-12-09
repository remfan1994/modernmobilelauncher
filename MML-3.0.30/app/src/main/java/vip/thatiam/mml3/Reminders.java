package vip.thatiam.mml3;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.service.notification.StatusBarNotification;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** The private file records the user's choice. The Android shade displays it. */
final class Reminders {
    static final String CHANNEL = "reminders";
    private static final ThreadPoolExecutor worker = new ThreadPoolExecutor(0, 1, 15, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(), task -> {
                Thread t = new Thread(task, "mml-reminders");
                t.setDaemon(true);
                return t;
            });
    interface Work { boolean run(Reminders pins) throws IOException; }
    interface Result { void done(boolean selected, String error); }

    // Serialize the file change and its platform side effect, including broadcasts.
    // A queued restore cannot bring back a card after a later Remove has completed.
    static void submit(Context context, Work work, Result result) {
        Context app = context.getApplicationContext();
        worker.execute(() -> {
            boolean selected = false;
            String error = null;
            try { selected = work.run(new Reminders(app)); }
            catch (IOException | RuntimeException e) {
                android.util.Log.e("MML", "Reminder operation failed.", e);
                error = e instanceof IOException ? "Could not read or save MML reminders."
                        : "Android could not update the reminder area.";
            }
            if (result != null) {
                final boolean value = selected;
                final String problem = error;
                new Handler(Looper.getMainLooper()).post(() -> result.done(value, problem));
            }
        });
    }

    private final Context context;
    private final ReminderStore store;
    private final NotificationManager manager;
    Reminders(Context context) {
        this.context = context;
        store = new ReminderStore(context.getFilesDir().toPath());
        manager = context.getSystemService(NotificationManager.class);
    }

    private Map<String, StatusBarNotification> active() {
        Map<String, StatusBarNotification> cards = new LinkedHashMap<>();
        for (StatusBarNotification n : manager.getActiveNotifications()) {
            if (n.getId() == ReminderReceiver.ID && n.getTag() != null
                    && CHANNEL.equals(n.getNotification().getChannelId())) cards.put(n.getTag(), n);
        }
        return cards;
    }

    // 3.0.29 kept only the Android card. Adopt its still-visible text once,
    // retaining the tag so its existing Delete action continues to work.
    private Map<String, ReminderStore.Card> saved(Map<String, StatusBarNotification> visible) throws IOException {
        Map<String, ReminderStore.Card> cards = store.read();
        if (cards != null) return cards;
        cards = new LinkedHashMap<>();
        if (visible == null) visible = active();
        for (StatusBarNotification n : visible.values()) {
            Notification old = n.getNotification();
            CharSequence title = old.extras.getCharSequence(Notification.EXTRA_TITLE);
            CharSequence body = old.extras.getCharSequence(Notification.EXTRA_BIG_TEXT);
            if (body == null) body = old.extras.getCharSequence(Notification.EXTRA_TEXT);
            cards.put(n.getTag(), new ReminderStore.Card(title == null ? "" : title.toString(),
                    body == null ? "" : body.toString(), old.when));
        }
        store.write(cards);
        return cards;
    }

    boolean contains(String tag) throws IOException { return saved(null).containsKey(tag); }

    private boolean channelEnabled() {
        if (!manager.areNotificationsEnabled()) return false;
        NotificationChannel channel = manager.getNotificationChannel(CHANNEL);
        if (channel == null) {
            channel = new NotificationChannel(CHANNEL, "Log reminders", NotificationManager.IMPORTANCE_LOW);
            channel.setLockscreenVisibility(Notification.VISIBILITY_SECRET);
            manager.createNotificationChannel(channel);
            channel = manager.getNotificationChannel(CHANNEL);
        }
        return channel != null && channel.getImportance() != NotificationManager.IMPORTANCE_NONE;
    }

    boolean pin(LogStore.Row row) throws IOException {
        if (!row.record.canNotify()) throw new IllegalArgumentException("This entry cannot be pinned");
        Map<String, ReminderStore.Card> cards = saved(null);
        String tag = row.tag();
        ReminderStore.Card card = cards.get(tag);
        if (card == null) {
            LogRecord r = row.record;
            card = new ReminderStore.Card(r.title.isEmpty() ? r.pkg : r.title,
                    r.body.isEmpty() ? r.displayTime(true) : r.body, System.currentTimeMillis());
            cards.put(tag, card);
            store.write(cards);
        }
        if (!channelEnabled()) return false; // The selection is saved while display is blocked.
        post(tag, card);
        return true;
    }

    boolean remove(String tag) throws IOException {
        Map<String, ReminderStore.Card> cards = saved(null);
        if (cards.remove(tag) != null) store.write(cards);
        manager.cancel(tag, ReminderReceiver.ID);
        return false;
    }

    boolean clear() throws IOException {
        store.write(new LinkedHashMap<>());
        for (String tag : active().keySet()) manager.cancel(tag, ReminderReceiver.ID);
        return false;
    }

    boolean restore() throws IOException {
        Map<String, StatusBarNotification> visible = active();
        Map<String, ReminderStore.Card> cards = saved(visible);
        RuntimeException failure = null;
        for (String tag : visible.keySet()) {
            if (cards.containsKey(tag)) continue;
            try { manager.cancel(tag, ReminderReceiver.ID); }
            catch (RuntimeException e) { failure = e; }
        }
        // Already visible cards keep their position. A platform failure on one
        // card must not prevent an unrelated appointment from being restored.
        cards.keySet().removeAll(visible.keySet()); // in-memory work list only
        if (!cards.isEmpty() && channelEnabled()) {
            for (Map.Entry<String, ReminderStore.Card> pin : cards.entrySet()) {
                try { post(pin.getKey(), pin.getValue()); }
                catch (RuntimeException e) { failure = e; }
            }
        }
        if (failure != null) throw failure;
        return true;
    }

    private void post(String tag, ReminderStore.Card card) {
        Intent open = new Intent(context, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent click = PendingIntent.getActivity(context, 0, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent delete = ReminderReceiver.deleteAction(context, tag);
        Notification n = new Notification.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_mml)
                .setContentTitle(card.title).setContentText(card.body)
                .setStyle(new Notification.BigTextStyle().bigText(card.body))
                .setContentIntent(click).setWhen(card.when).setOngoing(true).setOnlyAlertOnce(true)
                .addAction(new Notification.Action.Builder(R.drawable.ic_mml, "Delete", delete).build())
                .setVisibility(Notification.VISIBILITY_SECRET).build();
        manager.notify(tag, ReminderReceiver.ID, n);
    }
}
