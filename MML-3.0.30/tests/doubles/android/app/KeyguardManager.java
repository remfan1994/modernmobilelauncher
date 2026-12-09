package android.app;
public class KeyguardManager {
    public boolean showing, locked, fail;
    public int queries;
    public boolean isKeyguardLocked() { queries++; if (fail) throw new IllegalStateException(); return showing; }
    public boolean isDeviceLocked() { queries++; if (fail) throw new IllegalStateException(); return locked; }
}
