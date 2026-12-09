package android.content;
import java.util.HashMap;
import android.net.Uri;
public final class Intent {
    public static final String ACTION_BOOT_COMPLETED = "android.intent.action.BOOT_COMPLETED";
    public static final String ACTION_MY_PACKAGE_REPLACED = "android.intent.action.MY_PACKAGE_REPLACED";
    public static final int FLAG_ACTIVITY_NEW_TASK = 0x10000000, FLAG_ACTIVITY_CLEAR_TOP = 0x04000000;
    public Intent addFlags(int flags) { return this; }
    public static final String ACTION_SHUTDOWN = "android.intent.action.ACTION_SHUTDOWN";
    public static final String ACTION_SCREEN_ON = "android.intent.action.SCREEN_ON";
    public static final String ACTION_SCREEN_OFF = "android.intent.action.SCREEN_OFF";
    public static final String ACTION_USER_PRESENT = "android.intent.action.USER_PRESENT";
    public static final String ACTION_POWER_CONNECTED = "android.intent.action.POWER_CONNECTED";
    public static final String ACTION_POWER_DISCONNECTED = "android.intent.action.POWER_DISCONNECTED";
    public static final String ACTION_SEND = "android.intent.action.SEND";
    public static final String ACTION_PROCESS_TEXT = "android.intent.action.PROCESS_TEXT";
    public static final String EXTRA_TEXT = "android.intent.extra.TEXT";
    public static final String EXTRA_PROCESS_TEXT = "android.intent.extra.PROCESS_TEXT";
    private String action;
    private Uri data;
    private Class<?> component;
    private String type;
    private final HashMap<String, Object> extras = new HashMap<>();
    public Intent(String action) { this.action = action; }
    public Intent(Context context, Class<?> component) { this.component = component; }
    public Intent setAction(String value) { action = value; return this; }
    public Intent setData(Uri value) { data = value; return this; }
    public Uri getData() { return data; }
    public Class<?> getTargetClass() { return component; }
    public Intent setType(String type) { this.type = type; return this; }
    public Intent putExtra(String key, Object value) { extras.put(key, value); return this; }
    public String getAction() { return action; }
    public String getType() { return type; }
    public CharSequence getCharSequenceExtra(String key) { return (CharSequence) extras.get(key); }
}
