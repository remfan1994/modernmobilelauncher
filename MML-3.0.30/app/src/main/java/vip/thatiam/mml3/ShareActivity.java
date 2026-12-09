package vip.thatiam.mml3;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.widget.TextView;
import android.widget.Toast;

/** Android share target and read-only selected-text action. No independent storage. */
public final class ShareActivity extends Activity {
    private static final class InvalidText extends IllegalArgumentException {
        InvalidText(String message) { super(message); }
    }

    // Do not read URI streams, trust supplied package names, or execute shared text.
    static LogRecord recordFrom(Intent intent) {
        if (intent == null || !"text/plain".equals(intent.getType()))
            throw new InvalidText("Not saved. MML accepts plain text only.");
        boolean selected = Intent.ACTION_PROCESS_TEXT.equals(intent.getAction());
        if (!selected && !Intent.ACTION_SEND.equals(intent.getAction()))
            throw new InvalidText("Not saved. Unsupported text action.");
        CharSequence text = intent.getCharSequenceExtra(selected
                ? Intent.EXTRA_PROCESS_TEXT : Intent.EXTRA_TEXT);
        if (text == null || text.length() == 0)
            throw new InvalidText("Not saved. No text received.");
        // User submissions must not be silently truncated to the existing record limit.
        if (text.length() > LogRecord.MAX_BODY_CHARS)
            throw new InvalidText("Not saved. Select at most 8192 UTF-16 code units.");
        String plain = text.toString();
        if (plain.length() > LogRecord.MAX_BODY_CHARS)
            throw new InvalidText("Not saved. Select at most 8192 UTF-16 code units.");
        if (!plain.equals(LogRecord.canonicalText(plain)))
            throw new InvalidText("Not saved. Text contains unsupported control characters or invalid Unicode.");
        if (plain.trim().isEmpty())
            throw new InvalidText("Not saved. No text received.");
        return LogRecord.now(LogRecord.SHARED, "", selected ? "Selected text" : "Shared text", plain);
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        final Context app = getApplicationContext();
        // A recreated activity must never resubmit the same external intent.
        if (savedInstanceState != null) {
            Toast.makeText(app, "Check MML before retrying an interrupted log request.", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        final LogRecord record;
        try {
            record = recordFrom(getIntent());
        } catch (InvalidText e) {
            Toast.makeText(app, e.getMessage(), Toast.LENGTH_LONG).show();
            finish();
            return;
        } catch (RuntimeException e) {
            Toast.makeText(app, "Not saved. Invalid shared text.", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        Logger logger = Logger.get(app);
        TextView status = new TextView(this);
        boolean inverse = logger.prefs.getBoolean("inverse", false);
        status.setBackgroundColor(inverse ? 0xffb0b0b0 : 0xff101010);
        status.setTextColor(inverse ? 0xff101010 : 0xffb0b0b0);
        status.setTextSize(logger.prefs.getFloat("font", 16));
        status.setText("Adding text to MML...");
        setContentView(status);
        // Wait for admission to the bounded log buffer, not just queue acceptance.
        logger.append(record, error -> {
            Toast.makeText(app, error == null ? "Added to MML (pending file save)" : error,
                    error == null ? Toast.LENGTH_SHORT : Toast.LENGTH_LONG).show();
            if (!isFinishing() && !isDestroyed()) finish();
        });
        // No RESULT_OK / replacement text: PROCESS_TEXT must leave the selection intact.
    }
}
