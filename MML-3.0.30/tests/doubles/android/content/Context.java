package android.content;
public class Context {
    public static final int MODE_PRIVATE = 0, RECEIVER_NOT_EXPORTED = 4, RECEIVER_EXPORTED = 2;
    private java.io.File files;
    public Context() { }
    public Context(java.io.File files) { this.files = files; }
    public java.io.File getFilesDir() {
        if (files == null) {
            try { files = java.nio.file.Files.createTempDirectory("mml-host-files").toFile(); }
            catch (java.io.IOException e) { throw new IllegalStateException(e); }
        }
        return files;
    }
    private BroadcastReceiver shutdownReceiver;
    private IntentFilter eventFilter;
    public int receiverRegistrations;
    public final android.app.KeyguardManager keyguard = new android.app.KeyguardManager();
    public boolean missingKeyguard;
    public void systemEvent(String action) {
        if (eventFilter != null && eventFilter.hasAction(action)) shutdownReceiver.onReceive(this, new Intent(action));
    }
    public Intent registerReceiver(BroadcastReceiver r, IntentFilter f, int flags) {
        receiverRegistrations++;
        if (f.hasAction(Intent.ACTION_SHUTDOWN) && flags == RECEIVER_EXPORTED) {
            shutdownReceiver = r; eventFilter = f;
        }
        return null;
    }
    public BroadcastReceiver.PendingResult shutdown() {
        shutdownReceiver.onReceive(this, new Intent(Intent.ACTION_SHUTDOWN));
        return shutdownReceiver.lastResult;
    }
    private final android.app.NotificationManager manager = new android.app.NotificationManager();
    public <T> T getSystemService(Class<T> cls) {
        return cls.isInstance(manager) ? cls.cast(manager) : !missingKeyguard && cls.isInstance(keyguard) ? cls.cast(keyguard) : null;
    }
    private final ContentResolver resolver = new ContentResolver();
    public ContentResolver getContentResolver() { return resolver; }
    private final SharedPreferences prefs = new SharedPreferences();
    public Context getApplicationContext() { return this; }
    public SharedPreferences getSharedPreferences(String name, int mode) { return prefs; }
}
