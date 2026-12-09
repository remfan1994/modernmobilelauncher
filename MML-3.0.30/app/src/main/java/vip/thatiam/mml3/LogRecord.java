package vip.thatiam.mml3;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.nio.charset.StandardCharsets;

/** One human-readable UTF-8 line. No serialization library or database. */
final class LogRecord {
    static final String NOTIFICATION = "NOTIFICATION";
    static final String LAUNCH = "LAUNCH";
    static final String SESSION = "SESSION";
    static final String SHARED = "SHARED";
    static final String DEVICE = "DEVICE";
    static final int MAX_TITLE_CHARS = 4096, MAX_BODY_CHARS = 8192;
    final String time, kind, pkg, title, body;
    // Transient notification identity. Never saved to the plain-text files.
    final String notificationKey;
    final long notificationPostTime;

    LogRecord(String time, String kind, String pkg, String title, String body) {
        this(time, kind, pkg, title, body, "", 0);
    }

    private LogRecord(String time, String kind, String pkg, String title, String body, String key, long postTime) {
        this.time = time;
        this.kind = kind;
        this.pkg = canonicalText(limit(pkg, 512));
        this.title = canonicalText(limit(title, MAX_TITLE_CHARS));
        this.body = canonicalText(limit(body, MAX_BODY_CHARS));
        // Neither a truncated prefix nor normalized text uniquely identifies
        // the original content action. Never offer an ambiguous live action.
        notificationKey = key != null && key.length() <= 4096
                && sameText(pkg, this.pkg) && sameText(title, this.title)
                && sameText(body, this.body) ? key : "";
        notificationPostTime = postTime;
    }

    static LogRecord now(String kind, String pkg, String title, String body) {
        return new LogRecord(OffsetDateTime.now().withNano(0).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME), kind, pkg, title, body);
    }

    static LogRecord notification(String pkg, String title, String body, String key, long postTime) {
        return new LogRecord(OffsetDateTime.now().withNano(0).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME),
                NOTIFICATION, pkg, title, body, key, postTime);
    }

    static LogRecord sessionStart() {
        return now(SESSION, "vip.thatiam.mml", "Session started.",
                "Not vegetarian?  www.bloodguiltcurse.net will change your mind.");
    }

    boolean visibleIn(boolean notificationsOnly) {
        return !notificationsOnly || NOTIFICATION.equals(kind) || SESSION.equals(kind) || SHARED.equals(kind);
    }

    // Display only: the saved ISO timestamp and all five fields remain untouched.
    private static final DateTimeFormatter SHORT_TIME = DateTimeFormatter.ofPattern("MMM d, HH:mm", Locale.US);
    private static final DateTimeFormatter DETAIL_TIME = DateTimeFormatter.ofPattern("MMM d, uuuu HH:mm:ss XXX", Locale.US);

    String displayTime(boolean detail) {
        return OffsetDateTime.parse(time).format(detail ? DETAIL_TIME : SHORT_TIME);
    }

    // Monochrome markers are shapes, not color codes, and are display-only.
    String marker() {
        switch (kind) {
            case SESSION: return "\u2022";       // filled circle
            case NOTIFICATION: return "\u25cb";  // open circle
            case LAUNCH: return "\u25b2";        // filled triangle
            case SHARED: return "\u25a0";        // filled square
            case DEVICE: return "\u25c6";        // filled diamond
            default: return "-";
        }
    }
    String displayKind() { return marker() + "\u00a0" + kind; }

    boolean canDelete() { return !SESSION.equals(kind); }
    boolean canNotify() { return !DEVICE.equals(kind); }

    // The touch target is the row, not a minimum number of text lines.
    // Respect actual scaled font metrics, with a hard one-line cap at 30 sp.
    static int fullRowLines(float fontSp, int heightPx, int verticalPaddingPx, int lineHeightPx) {
        if (fontSp >= 30f) return 1;
        return Math.max(1, Math.min(3, (heightPx - verticalPaddingPx) / Math.max(1, lineHeightPx)));
    }

    String displayRow(boolean detailed) {
        String heading = title.isEmpty() ? pkg : title;
        if (detailed) {
            String header = displayTime(false) + (SESSION.equals(kind) ? "\n" : "  ") + displayKind();
            return header + "\n" + heading + (body.isEmpty() ? "" : "\n" + limit(body, 600));
        }
        // Put the event/subject before metadata: at 30 sp the timestamp
        // alone must not hide User present, Screen on, or a notification title.
        // Session keeps its marker and warning ahead of its timestamp.
        StringBuilder prefix = new StringBuilder(241);
        if (SESSION.equals(kind)) {
            appendPrefix(prefix, displayKind());
            appendPrefix(prefix, "  ");
            appendPrefix(prefix, body);
            appendPrefix(prefix, "  ");
            appendPrefix(prefix, displayTime(false));
        } else {
            appendPrefix(prefix, marker());
            appendPrefix(prefix, "\u00a0");
            appendPrefix(prefix, heading.isEmpty() ? kind : heading);
            appendPrefix(prefix, "  ");
            appendPrefix(prefix, displayTime(false));
            if (!body.isEmpty()) { appendPrefix(prefix, "  "); appendPrefix(prefix, body); }
            if (!DEVICE.equals(kind)) { appendPrefix(prefix, "  "); appendPrefix(prefix, kind); }
        }
        // One logical line; native TextView wraps only within the fixed budget.
        return limit(prefix.toString().replace('\n', ' ').replace('\r', ' ').replace('\t', ' '), 240);
    }

    private static void appendPrefix(StringBuilder out, String value) {
        // One extra code unit distinguishes a complete preview from truncation.
        out.append(value, 0, Math.min(value.length(), 241 - out.length()));
    }

    byte[] bytes() {
        return (escape(time) + '\t' + escape(kind) + '\t' + escape(pkg) + '\t'
                + escape(title) + '\t' + escape(body) + '\n').getBytes(StandardCharsets.UTF_8);
    }

    static LogRecord parse(String line) {
        String[] fields = line.split("\t", -1);
        if (fields.length != 5 || !(NOTIFICATION.equals(fields[1]) || LAUNCH.equals(fields[1]) || SESSION.equals(fields[1]) || SHARED.equals(fields[1]) || DEVICE.equals(fields[1]))) return null;
        try {
            OffsetDateTime.parse(fields[0]);
            if (fields[0].length() < 10 || !fields[0].substring(0, 10).matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) return null;
            String pkg = unescape(fields[2]), title = unescape(fields[3]), body = unescape(fields[4]);
            // Parsing is validation, not capture. An archive line that would
            // change during record construction is not an exact saved record.
            if (pkg.length() > 512 || title.length() > MAX_TITLE_CHARS || body.length() > MAX_BODY_CHARS) return null;
            LogRecord record = new LogRecord(fields[0], fields[1], pkg, title, body);
            return pkg.equals(record.pkg) && title.equals(record.title) && body.equals(record.body) ? record : null;
        } catch (RuntimeException e) { return null; }
    }

    private static String limit(String s, int max) {
        if (s == null) return "";
        if (s.length() <= max) return s;
        int end = max - 15;
        if (Character.isHighSurrogate(s.charAt(end - 1))) end--;
        return s.substring(0, end) + " [truncated]";
    }

    private static boolean sameText(String original, String retained) {
        return original == null ? retained.isEmpty() : original.equals(retained);
    }

    // Match the existing archive encoding before a record enters the live log.
    // TAB, CR and LF already have lossless escapes. Other ISO controls were
    // written as spaces, and Java's UTF-8 encoder replaced lone surrogates with
    // '?'. Keep valid surrogate pairs intact. Allocate only on invalid input.
    static String canonicalText(String text) {
        char[] corrected = null;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i), replacement;
            if (Character.isHighSurrogate(c) && i + 1 < text.length()
                    && Character.isLowSurrogate(text.charAt(i + 1))) { i++; continue; }
            if (Character.isSurrogate(c)) replacement = '?';
            else if (Character.isISOControl(c) && c != '\t' && c != '\r' && c != '\n') replacement = ' ';
            else continue;
            if (corrected == null) corrected = text.toCharArray();
            corrected[i] = replacement;
        }
        return corrected == null ? text : new String(corrected);
    }

    private static String escape(String s) {
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '\\': out.append("\\\\"); break;
                case '\t': out.append("\\t"); break;
                case '\r': out.append("\\r"); break;
                case '\n': out.append("\\n"); break;
                default: out.append(Character.isISOControl(c) ? ' ' : c);
            }
        }
        return out.toString();
    }

    private static String unescape(String s) {
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != '\\') {
                if (Character.isISOControl(c)) throw new IllegalArgumentException("Unescaped log control character");
                out.append(c); continue;
            }
            if (i + 1 >= s.length()) throw new IllegalArgumentException("Incomplete log escape");
            switch (s.charAt(++i)) {
                case '\\': out.append('\\'); break;
                case 't': out.append('\t'); break;
                case 'r': out.append('\r'); break;
                case 'n': out.append('\n'); break;
                default: throw new IllegalArgumentException("Invalid log escape");
            }
        }
        return out.toString();
    }
}
