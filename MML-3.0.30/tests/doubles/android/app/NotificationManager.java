package android.app;
import java.util.HashMap;
import java.util.Map;
import android.service.notification.StatusBarNotification;
public final class NotificationManager {
    public static final int IMPORTANCE_LOW = 2, IMPORTANCE_NONE = 0;
    private final Map<String, StatusBarNotification> active = new HashMap<>();
    private final Map<String, NotificationChannel> channels = new HashMap<>();
    public boolean failCancel, failPost, enabled = true;
    public String failTag;
    public int posts;
    private String key(String tag, int id) { return id + ":" + tag; }
    public boolean areNotificationsEnabled() { return enabled; }
    public void createNotificationChannel(NotificationChannel c) { channels.putIfAbsent(c.id, c); }
    public NotificationChannel getNotificationChannel(String id) { return channels.get(id); }
    public void notify(String tag, int id, Notification n) {
        if (failPost || tag.equals(failTag)) throw new IllegalStateException("injected post failure");
        active.put(key(tag, id), new StatusBarNotification(tag, id, n));
        posts++;
    }
    public void add(String tag, int id) { notify(tag, id, new Notification.Builder(null, "reminders").build()); }
    public StatusBarNotification[] getActiveNotifications() {
        return active.values().toArray(new StatusBarNotification[0]);
    }
    public boolean contains(String tag, int id) { return active.containsKey(key(tag, id)); }
    public void cancel(String tag, int id) {
        if (failCancel) throw new IllegalStateException("injected system service failure");
        active.remove(key(tag, id));
    }
}
