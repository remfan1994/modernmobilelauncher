package vip.thatiam.mml3;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.regex.Matcher;

/** Three byte budgets. Old versions' filenames are outside this policy. */
final class Retention {
    static final int DEFAULT_MEMORY_KIB = 256, DEFAULT_FILE_KIB = 1024, DEFAULT_TOTAL_MIB = 32;
    static final class Limits {
        final int memoryKib, fileKib, totalMib;
        Limits(int memoryKib, int fileKib, int totalMib) {
            this.memoryKib = Math.max(64, Math.min(4096, memoryKib));
            this.fileKib = fileKib == 0 ? 0 : Math.max(64, Math.min(65536, fileKib));
            this.totalMib = totalMib == 0 ? 0 : Math.max(1, Math.min(4096, totalMib));
        }
        long memoryBytes() { return memoryKib * 1024L; }
        long totalBytes() { return totalMib == 0 ? Long.MAX_VALUE : totalMib * 1048576L; }
        long fileBytes() { return Math.min(totalBytes(), fileKib == 0 ? Long.MAX_VALUE : fileKib * 1024L); }
    }
    private static final DateTimeFormatter SESSION_TIME = DateTimeFormatter
            .ofPattern("uuuu-MM-dd_HH-mm-ss.SSS'Z'", Locale.ROOT)
            .withResolverStyle(ResolverStyle.STRICT).withZone(ZoneOffset.UTC);
    private static final Pattern MANAGED = Pattern.compile("MML3-session-([0-9]{4}-[0-9]{2}-[0-9]{2}_[0-9]{2}-[0-9]{2}-[0-9]{2}\\.[0-9]{3}Z)-([0-9]{8})\\.log\\.txt");
    static boolean managed(String name) {
        if (name == null) return false;
        Matcher match = MANAGED.matcher(name);
        if (!match.matches() || "00000000".equals(match.group(2))) return false;
        // A digit-shaped timestamp alone is not proof of a writer-generated
        // name. Impossible dates/times must stay outside automatic deletion.
        try { LocalDateTime.parse(match.group(1), SESSION_TIME); return true; }
        catch (DateTimeParseException e) { return false; }
    }
    static String sessionName(Instant start) {
        return "MML3-session-" + SESSION_TIME.format(start);
    }
    static String fileName(String session, long sequence) {
        if (sequence < 1 || sequence > 99999999L) throw new IllegalStateException("Log segment sequence exhausted");
        return String.format(Locale.ROOT, "%s-%08d.log.txt", session, sequence);
    }
}
