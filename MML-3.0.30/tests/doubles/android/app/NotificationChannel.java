package android.app;
public final class NotificationChannel {
    final String id;
    public int importance;
    public NotificationChannel(String id, CharSequence name, int importance) {
        this.id = id;
        this.importance = importance;
    }
    public void setLockscreenVisibility(int visibility) {}
    public int getImportance() { return importance; }
}
