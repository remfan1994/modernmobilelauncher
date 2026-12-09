package android.database;
import java.util.List;
public final class Cursor implements AutoCloseable {
    private final List<Object[]> rows;
    private int i = -1;
    private static final java.util.concurrent.atomic.AtomicInteger open = new java.util.concurrent.atomic.AtomicInteger();
    private boolean closed;
    public Cursor(List<Object[]> rows) { this.rows = rows; open.incrementAndGet(); }
    public static int openCount() { return open.get(); }
    public boolean moveToNext() { return ++i < rows.size(); }
    public boolean moveToFirst() { i = 0; return !rows.isEmpty(); }
    public String getString(int col) { return (String) rows.get(i)[col]; }
    public long getLong(int col) { return ((Number) rows.get(i)[col]).longValue(); }
    public boolean isNull(int col) { return rows.get(i)[col] == null; }
    public void close() { if (!closed) { closed = true; open.decrementAndGet(); } }
}
