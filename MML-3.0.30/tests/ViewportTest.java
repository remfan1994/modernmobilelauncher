package vip.thatiam.mml3;

/** Pure row-selection policy used by Home after FIFO spill or deletion. */
public final class ViewportTest {
    private static int checks;
    private static void check(boolean ok, String why) { checks++; if (!ok) throw new AssertionError(why); }
    private static LogStore.Row row(long sequence) {
        return new LogStore.Row("session", sequence, LogRecord.now(LogRecord.NOTIFICATION, "app", "event", ""));
    }
    private static LogStore.Page page(String previous, LogStore.Row... rows) {
        LogStore.Page p = new LogStore.Page(previous, false);
        java.util.Collections.addAll(p.rows, rows); return p;
    }
    public static void main(String[] args) {
        LogStore.Row a = row(1), b = row(2), c = row(3), d = row(4), e = row(5);
        check(page("",e,d,c,b,a).positionFor(c)==2,"exact surviving anchor");
        check(page("",e,d,b,a).positionFor(c)==2,"deleted anchor selects next older surviving row");
        check(page("",e,d,c).positionFor(a)==2,"missing old anchor without archive selects oldest surviving row");
        check(page("saved.log.txt",e,d,c).positionFor(b)==3,"spilled anchor selects archive boundary");
        check(page("saved.log.txt").positionFor(b)==0,"manual save of every pending row selects archive boundary");
        check(page("").positionFor(b)==0,"empty page fallback");
        check(page("saved.log.txt",e,d,c).positionFor(null)==0,"follow latest if no reading anchor");
        check(page("saved.log.txt",e,d,c).positionFor(c)==2,"surviving oldest remains selected even with archive");
        System.out.println("PASS: viewport selection after deletion and FIFO spill: " + checks + " checks.");
    }
}
