package android.app;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.widget.TextView;
public class Activity extends Context {
    private Intent intent;
    private volatile boolean finished;
    public void setIntent(Intent value) { intent = value; }
    public Intent getIntent() { return intent; }
    protected void onCreate(Bundle state) { }
    public void setContentView(TextView view) { }
    public void finish() { finished = true; }
    public boolean isFinishing() { return finished; }
    public boolean isDestroyed() { return false; }
}
