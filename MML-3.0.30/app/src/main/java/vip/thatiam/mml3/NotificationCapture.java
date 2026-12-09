package vip.thatiam.mml3;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Person;
import android.app.Notification.MessagingStyle.Message;
import android.os.Bundle;
import android.os.Parcelable;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.time.Instant;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.regex.Pattern;

/** Android invokes this listener on events. It does not poll or start itself. */
public final class NotificationCapture extends NotificationListenerService {
    // Android dispatches listener callbacks on the main thread (API 24+).
    // Retain only the connected service, not notifications or PendingIntents.
    private static NotificationCapture active;
    // Only active call notifications need update tracking. Store bounded text,
    // never a Notification, PendingIntent or historical call list.
    private static final int MAX_TRACKED_CALLS = 16;
    private final LinkedHashMap<String, CallText> calls = new LinkedHashMap<>();
    private static final Pattern TIMER = Pattern.compile("(?<![\\p{L}\\p{N}_:])[0-9]+:[0-5][0-9](?::[0-5][0-9])?(?![\\p{L}\\p{N}_:])");

    private static final class CallText {
        final String title, body;
        CallText(LogRecord r) {
            title = normalize(r.title);
            body = normalize(r.body);
        }
        private static String normalize(String text) {
            // Escape literal hashes before inserting a distinct timer token.
            // A literal '#' or '#T' must not compare equal to an elapsed time.
            return TIMER.matcher(text.replace("#", "##")).replaceAll("#T");
        }
        boolean matches(CallText other) {
            return other != null && title.equals(other.title) && body.equals(other.body);
        }
    }

    @Override public void onNotificationRemoved(StatusBarNotification sbn) {
        if (sbn != null) calls.remove(sbn.getKey());
    }

    @Override public void onListenerConnected() {
        active = this;
        Logger.get(this).connected(true);
    }
    @Override public void onListenerDisconnected() {
        calls.clear();
        if (active == this) { active = null; Logger.get(this).connected(false); }
    }
    @Override public void onDestroy() {
        calls.clear();
        if (active == this) { active = null; Logger.get(this).connected(false); }
        super.onDestroy();
    }
    // Called only in response to a foreground user tap. One keyed lookup;
    // never poll, keep an action cache, or substitute a newer notification.
    static boolean open(LogRecord r) {
        NotificationCapture listener = active;
        if (listener == null || !LogRecord.NOTIFICATION.equals(r.kind) || r.notificationKey.isEmpty()) return false;
        try {
            StatusBarNotification[] found = listener.getActiveNotifications(new String[]{r.notificationKey});
            if (found == null) return false;
            for (StatusBarNotification sbn : found) {
                if (sbn == null || !r.notificationKey.equals(sbn.getKey())
                        || !r.pkg.equals(sbn.getPackageName()) || r.notificationPostTime != sbn.getPostTime()) continue;
                Notification n = sbn.getNotification();
                if (n == null || n.contentIntent == null) return false;
                // Some updates can reuse the key and post time. Also compare
                // the bounded text that was actually captured. No action cache.
                LogRecord current = notificationRecord(sbn, n);
                if (current.notificationKey.isEmpty() || !r.title.equals(current.title) || !r.body.equals(current.body)) return false;
                n.contentIntent.send();
                return true;
            }
        } catch (PendingIntent.CanceledException | RuntimeException e) {
            // Source notification removed, replaced, canceled or inaccessible.
        }
        return false;
    }
    // The record already retains its source package. Do not reconstruct or
    // retain arbitrary PendingIntents after dismissal. Use a normal launcher
    // action for that exact package if the original live action cannot run.
    static boolean openOrLaunch(LogRecord r, java.util.function.BooleanSupplier launch) {
        if (!LogRecord.NOTIFICATION.equals(r.kind)) return false;
        return open(r) || (!r.pkg.isEmpty() && launch.getAsBoolean());
    }
    private static String text(Bundle extras, String key, int max) {
        if (extras == null) return "";
        CharSequence s = extras.getCharSequence(key);
        if (s == null) return "";
        // Bound conversion before constructing a String; LogRecord adds the truncation marker.
        return s.length() > max ? s.subSequence(0, max + 1).toString() : s.toString();
    }
    /** One existing body budget, not a separate conversation history. */
    private static final class MessageText {
        private static final int MAX_MESSAGES = 25;
        final StringBuilder body;
        boolean complete = true, media = false;
        MessageText(String summary) { body = new StringBuilder(summary); }
        void add(CharSequence value) {
            if (value == null) return;
            int remaining = LogRecord.MAX_BODY_CHARS + 1 - body.length();
            if (remaining > 0) body.append(value, 0, Math.min(remaining, value.length()));
        }
        void section(String label) {
            if (body.length() != 0) add("\n\n");
            add(label);
        }
        // The platform parser understands native and compatible message bundles.
        // Bound even an abnormal third-party array before invoking that parser.
        @SuppressWarnings("deprecation")
        void messages(Bundle extras, String key, String label, Person self) {
            if (body.length() > LogRecord.MAX_BODY_CHARS) return;
            Parcelable[] raw;
            try {
                if (!extras.containsKey(key)) return;
                raw = extras.getParcelableArray(key);
                if (raw == null) { complete = false; return; }
            } catch (RuntimeException e) { complete = false; return; }
            int first = Math.max(0, raw.length - MAX_MESSAGES);
            if (first != 0) complete = false;
            boolean started = false;
            // Isolate the platform decoder and rendering per item. One bad
            // message must not hide its readable neighbors or leave a partial
            // timestamp/sender in the immutable log. Reuse one tiny input array.
            Parcelable[] single = new Parcelable[1];
            for (int i = raw.length - 1; i >= first && body.length() <= LogRecord.MAX_BODY_CHARS; i--) {
                int before = body.length();
                try {
                    single[0] = raw[i];
                    List<Message> decoded = Message.getMessagesFromBundleArray(single);
                    if (decoded.size() != 1) { complete = false; continue; }
                    Message m = decoded.get(0);
                    if (!started) section(label);
                    add("\n");
                    add(Instant.ofEpochMilli(m.getTimestamp()).toString());
                    add(" ");
                    Person sender = m.getSenderPerson();
                    Person display = sender == null ? self : sender;
                    CharSequence name = display == null ? null : display.getName();
                    add(name == null || name.length() == 0 ? (sender == null ? "[self]" : "[unnamed sender]") : name);
                    add(": ");
                    add(m.getText());
                    if (m.getDataMimeType() != null || m.getDataUri() != null) {
                        add(" [Attachment: ");
                        add(m.getDataMimeType() == null ? "unknown type" : m.getDataMimeType());
                        add("]");
                        // Do not read or retain private content URIs. A media
                        // change cannot be identified from fallback text alone.
                        media = true;
                    }
                    started = true;
                } catch (RuntimeException e) {
                    body.setLength(before);
                    complete = false;
                }
            }
        }
    }

    private static LogRecord notificationRecord(StatusBarNotification sbn, Notification n) {
        String title = text(n.extras, Notification.EXTRA_TITLE, LogRecord.MAX_TITLE_CHARS);
        String body = text(n.extras, Notification.EXTRA_BIG_TEXT, LogRecord.MAX_BODY_CHARS);
        if (body.isEmpty()) body = text(n.extras, Notification.EXTRA_TEXT, LogRecord.MAX_BODY_CHARS);
        if (body.isEmpty() && n.extras != null) {
            CharSequence[] lines = n.extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
            if (lines != null) {
                StringBuilder joined = new StringBuilder();
                boolean first = true;
                for (CharSequence line : lines) {
                    if (line == null) continue;
                    // Empty lines are content too. Keep their separators, and
                    // stop at the same extra-character truncation sentinel.
                    if (!first) joined.append('\n');
                    first = false;
                    int remaining = LogRecord.MAX_BODY_CHARS + 1 - joined.length();
                    if (remaining <= 0) break;
                    joined.append(line, 0, Math.min(remaining, line.length()));
                    if (joined.length() > LogRecord.MAX_BODY_CHARS) break;
                }
                body = joined.toString();
            }
        }
        String actionKey = sbn.getKey();
        Bundle extras = n.extras;
        if (extras != null && (extras.containsKey(Notification.EXTRA_MESSAGES)
                || extras.containsKey(Notification.EXTRA_HISTORIC_MESSAGES))) {
            MessageText detail = new MessageText(body);
            Person self = null;
            int beforeConversation = detail.body.length();
            try {
                CharSequence conversation = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE);
                if (conversation != null && conversation.length() != 0 && !title.contentEquals(conversation)) {
                    detail.section("Conversation: ");
                    detail.add(conversation);
                }
            } catch (RuntimeException e) {
                detail.body.setLength(beforeConversation);
                detail.complete = false;
            }
            try {
                self = extras.getParcelable(Notification.EXTRA_MESSAGING_PERSON, Person.class);
            } catch (RuntimeException e) { detail.complete = false; }
            detail.messages(extras, Notification.EXTRA_MESSAGES, "Messages (newest first):", self);
            detail.messages(extras, Notification.EXTRA_HISTORIC_MESSAGES, "Earlier message context (newest first):", self);
            if (!detail.complete) detail.section("[Message details incomplete]");
            if (!detail.complete || detail.media) actionKey = "";
            body = detail.body.toString();
        }
        return LogRecord.notification(sbn.getPackageName(), title, body, actionKey, sbn.getPostTime());
    }
    @Override public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn == null || getPackageName().equals(sbn.getPackageName())) return;
        Logger logger = Logger.get(this);
        if (logger.folder().isEmpty()) return;
        Notification n = sbn.getNotification();
        if (n == null) {
            calls.remove(sbn.getKey());
            return;
        }
        try {
            LogRecord row = notificationRecord(sbn, n);
            String key = row.notificationKey;
            if (key.isEmpty() || !(Notification.CATEGORY_CALL.equals(n.category)
                    || "Call in progress".equalsIgnoreCase(row.title.trim())
                    || "Call in progress".equalsIgnoreCase(row.body.trim()))) {
                calls.remove(sbn.getKey());
                logger.append(row);
                return;
            }
            CallText current = new CallText(row);
            if (current.matches(calls.get(key))) return;
            if (!calls.containsKey(key) && calls.size() >= MAX_TRACKED_CALLS)
                calls.remove(calls.keySet().iterator().next());
            calls.put(key, current);
            logger.append(row, error -> {
                // Allow the next refresh to retry a failed write. A late
                // failure must not clear a newer call state for the same key.
                if (error != null && calls.get(key) == current) calls.remove(key);
            });
        } catch (RuntimeException e) {
            // A malformed third-party parcel must not crash the system-bound listener.
            // Its content is unknown, so the next readable state must not be
            // suppressed by a cache entry from before this event.
            calls.remove(sbn.getKey());
            logger.append(LogRecord.notification(sbn.getPackageName(), "Notification", "[Text unavailable]", "", sbn.getPostTime()));
        }
    }
}
