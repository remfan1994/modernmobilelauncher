package android.widget;
import android.content.Context;
public final class Toast {
    public static final int LENGTH_SHORT = 0, LENGTH_LONG = 1;
    public static volatile String last;
    private final String text;
    private Toast(String text) { this.text = text; }
    public static Toast makeText(Context c, CharSequence text, int duration) { return new Toast(text.toString()); }
    public void show() { last = text; }
}
