package android.service.notification;
import android.content.Context;
public class NotificationListenerService extends Context {
    public StatusBarNotification[] activeNotifications = new StatusBarNotification[0];
    public int lookups;
    public String[] lastKeys;
    public void onListenerConnected() { }
    public void onListenerDisconnected() { }
    public void onNotificationPosted(StatusBarNotification sbn) { }
    public void onNotificationRemoved(StatusBarNotification sbn) { }
    public void onDestroy() { }
    public String getPackageName() { return "vip.thatiam.mml3"; }
    public StatusBarNotification[] getActiveNotifications(String[] keys) {
        lookups++; lastKeys = keys;
        return activeNotifications;
    }
}
