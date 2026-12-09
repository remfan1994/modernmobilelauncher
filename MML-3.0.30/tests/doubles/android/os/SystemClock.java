package android.os;
/** Deterministic monotonic time; tests advance it without sleeping. */
public final class SystemClock {
    public static long now = 100000;
    public static long elapsedRealtime() { return now; }
}
