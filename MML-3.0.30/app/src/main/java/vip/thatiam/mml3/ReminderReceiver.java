package vip.thatiam.mml3;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

/** Handles the shade Delete action and restores private reminders after boot or update. */
public final class ReminderReceiver extends BroadcastReceiver {
    static final int ID = 1;
    private static final String ACTION = "vip.thatiam.mml3.DELETE_REMINDER";
    private static final String SCHEME = "mml-reminder";

    static PendingIntent deleteAction(Context context, String tag) {
        Intent intent = new Intent(context, ReminderReceiver.class).setAction(ACTION)
                .setData(Uri.fromParts(SCHEME, tag, null));
        return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE);
    }

    @Override public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        Reminders.Work operation;
        if (Intent.ACTION_BOOT_COMPLETED.equals(action) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            operation = Reminders::restore;
        } else if (ACTION.equals(action)) {
            Uri data = intent.getData();
            if (data == null || !SCHEME.equals(data.getScheme())) return;
            String tag = data.getSchemeSpecificPart();
            if (tag == null || tag.isEmpty()) return;
            operation = pins -> pins.remove(tag);
        } else return;
        PendingResult pending = goAsync();
        Reminders.submit(context, operation, (unused, error) -> pending.finish());
    }
}
