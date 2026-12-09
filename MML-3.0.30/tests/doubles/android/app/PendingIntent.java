package android.app;
import android.content.Context;
import android.content.Intent;
public final class PendingIntent {
    public static final int FLAG_UPDATE_CURRENT = 1 << 27;
    public static PendingIntent getActivity(Context c, int requestCode, Intent i, int flags) {
        return new PendingIntent(i, flags);
    }
    public static final int FLAG_IMMUTABLE = 1 << 26;
    public static final class CanceledException extends Exception { }
    public int sends;
    public boolean canceled;
    public void send() throws CanceledException { if (canceled) throw new CanceledException(); sends++; }
    public final Intent intent;
    public final int flags;
    private PendingIntent(Intent intent, int flags) { this.intent = intent; this.flags = flags; }
    public static PendingIntent getBroadcast(Context c, int requestCode, Intent i, int flags) {
        return new PendingIntent(i, flags);
    }
}
