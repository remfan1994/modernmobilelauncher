package vip.thatiam.mml3;

import java.util.Arrays;

public final class DisplayTest {
    private static int checks;
    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }
    public static void main(String[] args) {
        String stamp = "2026-11-25T15:57:43.123456-08:00";
        LogRecord r = new LogRecord(stamp, LogRecord.NOTIFICATION, "example.app", "Subject", "first\nsecond\tthird\rfourth");
        byte[] before = r.bytes();
        check(r.displayTime(false).equals("Nov 25, 15:57"), "short timestamp");
        check(r.displayTime(true).equals("Nov 25, 2026 15:57:43 -08:00"), "detail time with year and offset");
        check(r.displayRow(true).equals("Nov 25, 15:57  \u25cb\u00a0NOTIFICATION\nSubject\nfirst\nsecond\tthird\rfourth"), "detail preview preserves structure");
        check(r.displayRow(false).equals("\u25cb\u00a0Subject  Nov 25, 15:57  first second third fourth  NOTIFICATION"), "full overview on a single logical line");
        check(Arrays.equals(before, r.bytes()), "display does not mutate saved bytes");
        LogRecord session = LogRecord.sessionStart();
        check(session.displayKind().equals("\u2022\u00a0SESSION"), "session bullet");
        check(session.displayRow(true).startsWith(session.displayTime(false) + "\n\u2022\u00a0SESSION\n"), "session bullet and kind together on their own line");
        check(session.displayRow(false).startsWith("\u2022\u00a0SESSION"), "compact session bullet and kind together");
        check(session.displayRow(true).contains(session.body), "warning visible in notification view");
        check(session.displayRow(false).contains(session.body), "warning included in full summary");
        check(session.visibleIn(true) && session.visibleIn(false), "session remains in both filters");
        LogRecord launch = new LogRecord(stamp, LogRecord.LAUNCH, "example.app", "", "");
        check(launch.displayRow(false).startsWith("\u25b2\u00a0example.app"), "empty title uses package");
        check(!launch.visibleIn(true) && launch.visibleIn(false), "full includes launches");
        LogRecord shared = new LogRecord(stamp, LogRecord.SHARED, "", "Selected text", "hello\nworld");
        check(shared.displayRow(false).startsWith("\u25a0\u00a0Selected text  Nov 25, 15:57  hello world"), "compact shared text");
        check(shared.visibleIn(true) && shared.visibleIn(false), "shared text remains in both filters");
        char[] big = new char[8192]; Arrays.fill(big, 'x');
        LogRecord large = new LogRecord(stamp, LogRecord.NOTIFICATION, "app", "Title", new String(big));
        check(large.displayRow(false).length() < 300, "bounded compact preview");
        check(large.displayRow(true).length() < 700, "bounded detailed body preview");
        check(large.body.length() == 8192, "full saved body preserved");
        LogRecord old = new LogRecord("2024-01-01T00:00:00Z", LogRecord.NOTIFICATION, "app", "", "");
        check(old.displayTime(true).startsWith("Jan 1, 2024 00:00:00"), "older date remains clear in detail");
        check(LogRecord.fullRowLines(30, 96, 8, 10)==1,"30 sp always one line, even with spare space");
        check(LogRecord.fullRowLines(16, 48, 8, 19)==2,"two lines fit in ordinary 48 dp target");
        check(LogRecord.fullRowLines(12, 48, 8, 13)==3,"three small lines fit in the same target");
        check(LogRecord.fullRowLines(24, 48, 8, 28)==1,"one line when two cannot fit");
        check(LogRecord.fullRowLines(12, 48, 8, 54)==1,"large system font scaling never yields zero lines");
        LogRecord device = new LogRecord(stamp, LogRecord.DEVICE,"","User present (unlocked)","Device unlocked.");
        check(device.displayRow(false).startsWith("\u25c6\u00a0User present"),"presence event first");
        check(!session.canDelete() && r.canDelete() && launch.canDelete() && shared.canDelete() && device.canDelete(), "all ordinary entries deletable, session warning protected");
        check(!device.canNotify() && r.canNotify() && launch.canNotify() && shared.canNotify(),"only ordinary non-device reminder actions");
        check(session.displayRow(false).indexOf('\n')<0,"compact session on one logical line");
        java.util.HashSet<String> markers = new java.util.HashSet<>();
        for (LogRecord entry : Arrays.asList(r, launch, session, shared, device)) {
            check(markers.add(entry.marker()), "unique marker for " + entry.kind);
            check(entry.displayRow(false).startsWith(entry.marker() + "\u00a0"), "compact marker for " + entry.kind);
            check(entry.displayRow(true).contains(entry.displayKind()), "detailed marker for " + entry.kind);
            String line = new String(entry.bytes(), java.nio.charset.StandardCharsets.UTF_8);
            check(LogRecord.parse(line.substring(0, line.length()-1)).kind.equals(entry.kind), "file kind unchanged");
        }
        check(session.pkg.equals("vip.thatiam.mml"),"canonical installed package in new session marker");
        System.out.println("PASS: display formatting, " + checks + " assertions");
    }
}
