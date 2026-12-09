package android.service.notification;
import android.app.Notification;
public final class StatusBarNotification {
    private final String pkg, key;
    private final long time;
    private final Notification notification;
    public StatusBarNotification(String pkg, String key, long time, Notification notification) {
        this.pkg = pkg; this.key = key; this.time = time; this.notification = notification;
    }
    private String tag;
    private int id;
    public StatusBarNotification(String tag, int id, Notification n) {
        this("vip.thatiam.mml", tag, n.when, n);
        this.tag = tag;
        this.id = id;
    }
    public int getId() { return id; }
    public String getTag() { return tag; }
    public String getPackageName() { return pkg; }
    public String getKey() { return key; }
    public long getPostTime() { return time; }
    public Notification getNotification() { return notification; }
}
