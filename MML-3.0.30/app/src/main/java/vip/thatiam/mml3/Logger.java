package vip.thatiam.mml3;

import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** One worker owns the buffer and file operations; no periodic work. */
final class Logger {
    interface Observer { void changed(); }
    interface AppendCallback { void done(String error); }
    interface PageCallback { void done(LogStore.Page page, String error); }
    private static Logger instance;
    static synchronized Logger get(Context context) {
        if (instance == null) instance = new Logger(context.getApplicationContext());
        return instance;
    }
    final SharedPreferences prefs;
    private final LogStore store;
    private final Handler main = new Handler(Looper.getMainLooper());
    // Reserve one extra slot for a Home page and one for shutdown.
    // Bound queued records by bytes too.
    private static final int QUEUE_SLOTS = 512;
    private static final long QUEUE_BYTES = 1048576L;
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(0, 1, 15L,
            TimeUnit.SECONDS, new ArrayBlockingQueue<>(QUEUE_SLOTS + 2));
    private long queuedBytes;
    private final AtomicBoolean changePosted = new AtomicBoolean();
    private volatile Observer observer;
    private boolean sessionQueued, shuttingDown;
    private boolean sessionAccepted; // serial worker only; admission, not queue acceptance
    private volatile String error = ""; // last distinct failure, only for logcat deduplication

    private Logger(Context context) {
        prefs = context.getSharedPreferences("mml3-settings", Context.MODE_PRIVATE);
        store = new LogStore(context);
        // One application-context receiver for protected system events. No
        // polling, timers, extra service or usage-access permission. Every
        // registered action is a protected Android system broadcast; permit
        // delivery from privileged system senders, not arbitrary app events.
        try {
            IntentFilter events = new IntentFilter(Intent.ACTION_SHUTDOWN);
            events.addAction(Intent.ACTION_SCREEN_ON);
            events.addAction(Intent.ACTION_SCREEN_OFF);
            events.addAction(Intent.ACTION_USER_PRESENT);
            events.addAction(Intent.ACTION_POWER_CONNECTED);
            events.addAction(Intent.ACTION_POWER_DISCONNECTED);
            context.registerReceiver(new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent intent) {
                    if (intent == null) return;
                    String action = intent.getAction();
                    if (Intent.ACTION_SHUTDOWN.equals(action)) { shutdown(goAsync()); return; }
                    if (folder().isEmpty()) return;
                    LogRecord event = deviceEvent(c, action);
                    if (event != null) append(event);
                }
            }, events, Context.RECEIVER_EXPORTED);
        } catch (RuntimeException e) { failure("Device event registration failed.", e); }
    }
    String folder() { return prefs.getString("folder", ""); }
    String error() { return error; }
    void setObserver(Observer o) { observer = o; }
    void clearObserver(Observer o) { if (observer == o) observer = null; }
    void connected(boolean value) { if (value) startSession(); }
    // SCREEN_OFF is not proof that the lock screen has engaged. Sample the
    // public keyguard state once per delivered screen/presence event instead.
    static LogRecord deviceEvent(Context context, String action) {
        String title;
        if (Intent.ACTION_SCREEN_ON.equals(action)) title = "Screen on";
        else if (Intent.ACTION_SCREEN_OFF.equals(action)) title = "Screen off";
        else if (Intent.ACTION_USER_PRESENT.equals(action)) title = "User present";
        else if (Intent.ACTION_POWER_CONNECTED.equals(action))
            return LogRecord.now(LogRecord.DEVICE, "", "Power connected", "");
        else if (Intent.ACTION_POWER_DISCONNECTED.equals(action))
            return LogRecord.now(LogRecord.DEVICE, "", "Power disconnected", "");
        else return null;
        String body = "Lock state unknown.";
        try {
            KeyguardManager keyguard = context.getSystemService(KeyguardManager.class);
            if (keyguard != null) {
                boolean showing = keyguard.isKeyguardLocked();
                boolean locked = keyguard.isDeviceLocked();
                body = (showing ? "Lock screen showing." : "Lock screen clear.")
                        + (locked ? " Device locked." : " Device unlocked.");
                title += showing ? " (lock screen)" : locked ? " (device locked)" : " (unlocked)";
            }
        } catch (RuntimeException ignored) { /* keep the delivered event */ }
        return LogRecord.now(LogRecord.DEVICE, "", title, body);
    }
    private synchronized void failure(String message, Exception cause) {
        if (!message.equals(error)) {
            Log.e("MML", message, cause);
            error = message;
        }
    }
    synchronized void startSession() {
        if (sessionQueued || shuttingDown) return;
        String directory = folder();
        if (directory.isEmpty()) return;
        sessionQueued = submit(directory, LogStore.limits(prefs), LogRecord.sessionStart(), null);
    }
    void append(LogRecord record) { append(record, null); }
    synchronized void append(LogRecord record, AppendCallback callback) {
        String directory = folder();
        if (directory.isEmpty()) {
            completed(callback, "Not logged. Choose a log directory in MML Settings."); return;
        }
        startSession();
        if (!sessionQueued) {
            completed(callback, "Not logged. MML could not start its session."); return;
        }
        submit(directory, LogStore.limits(prefs), record, callback);
    }
    private void completed(AppendCallback callback, String message) {
        if (callback != null) main.post(() -> callback.done(message));
    }
    private void changed() {
        if (observer == null || !changePosted.compareAndSet(false, true)) return;
        if (!main.post(() -> {
            changePosted.set(false);
            Observer current = observer;
            if (current != null) current.changed();
        })) changePosted.set(false);
    }
    private boolean submit(String directory, Retention.Limits limits, LogRecord record, AppendCallback callback) {
        long cost = LogStore.memoryCost(record);
        if (shuttingDown || queuedBytes > QUEUE_BYTES - cost || worker.getQueue().size() >= QUEUE_SLOTS) {
            rejected(callback); return false;
        }
        queuedBytes += cost;
        try {
            worker.execute(() -> {
                String message = null;
                long before = store.revision();
                try {
                    // The initial marker request can fail asynchronously. A later
                    // ordinary request must not pass it, nor duplicate an admitted marker.
                    boolean marker = LogRecord.SESSION.equals(record.kind);
                    if (!sessionAccepted) {
                        store.append(directory, limits, marker ? record : LogRecord.sessionStart());
                        sessionAccepted = true;
                    }
                    if (!marker) store.append(directory, limits, record);
                }
                catch (Exception e) {
                    failure("A log entry could not be accepted. Check storage and free space.", e);
                    message = "Not logged. A pending log save failed; check MML storage.";
                } finally {
                    synchronized (Logger.this) {
                        queuedBytes -= cost;
                        // startSession/append hold this same lock when submitting.
                        // A failed initial admission can be retried on the next input.
                        sessionQueued = sessionAccepted;
                    }
                }
                if (store.revision() != before) changed();
                completed(callback, message);
            });
            return true;
        } catch (RejectedExecutionException e) {
            queuedBytes -= cost; rejected(callback); return false;
        }
    }
    private void rejected(AppendCallback callback) {
        failure("Log input unavailable or overloaded; an entry was not recorded.", new IllegalStateException("Log queue unavailable"));
        completed(callback, "Not logged. MML log is busy or shutting down.");
    }
    private boolean execute(Runnable task) { return execute(task, QUEUE_SLOTS); }
    private synchronized boolean execute(Runnable task, int queueLimit) {
        if (shuttingDown || worker.getQueue().size() >= queueLimit) return false;
        try { worker.execute(task); return true; }
        catch (RejectedExecutionException e) { return false; }
    }
    synchronized void applyLimits(AppendCallback callback) {
        final String directory = folder();
        final Retention.Limits limits = LogStore.limits(prefs);
        if (!execute(() -> {
            String message = null;
            long before = store.revision();
            try { store.applyLimits(directory, limits); }
            catch (Exception e) {
                failure("Log folder or limit change could not complete. Check storage.", e);
                message = "Could not apply log settings. Pending logs remain in the original folder's buffer.";
            }
            if (store.revision() != before) changed();
            completed(callback, message);
        })) {
            String message = "Log settings saved but not yet applied. Save pending log to retry.";
            failure(message, new IllegalStateException("Log queue unavailable"));
            completed(callback, message);
        }
    }
    synchronized void save(AppendCallback callback) {
        final String directory = folder();
        final Retention.Limits limits = LogStore.limits(prefs);
        if (!execute(() -> {
            long before = store.revision();
            String message = flush(directory, limits);
            if (store.revision() != before) changed();
            completed(callback, message);
        })) completed(callback, "Log busy. Try saving again.");
    }
    private String flush(String directory, Retention.Limits limits) {
        try { store.saveConfigured(directory, limits); return null; }
        catch (Exception e) {
            failure("Pending log save failed. Check storage and free space.", e);
            return "Could not finish saving logs or applying storage settings. Check MML storage.";
        }
    }
    private synchronized void shutdown(BroadcastReceiver.PendingResult result) {
        if (shuttingDown) { result.finish(); return; }
        shuttingDown = true;
        final String directory = folder();
        final Retention.Limits limits = LogStore.limits(prefs);
        try {
            worker.execute(() -> { try { flush(directory, limits); } finally { result.finish(); } });
        } catch (RejectedExecutionException e) {
            failure("Shutdown log save could not be queued.", e); result.finish();
        }
    }
    void deleteEntry(LogStore.Row row, AppendCallback callback) {
        if (!execute(() -> {
            if (store.deleteEntry(row)) {
                changed();
                completed(callback, null);
            } else completed(callback, "Entry is no longer in the live log. Saved log files are unchanged.");
        })) completed(callback, "Log busy. Try Delete again.");
    }
    void page(boolean notifications, PageCallback callback) { page(notifications, false, callback); }
    void page(boolean notifications, boolean refreshArchive, PageCallback callback) {
        if (!execute(() -> {
            final LogStore.Page page;
            try {
                if (refreshArchive) store.refreshPreviousFile();
                page = store.page(notifications);
            }
            catch (RuntimeException e) {
                failure("Could not read the live log.", e);
                completed(message -> callback.done(null, message), "Could not read the live log.");
                return;
            }
            main.post(() -> callback.done(page, null));
        }, QUEUE_SLOTS + 1)) completed(message -> callback.done(null, message), "Log busy. Reopen Logs to retry.");
    }
}
