package android.os;
public final class Handler {
    public static volatile boolean hold;
    private static final java.util.concurrent.ConcurrentLinkedQueue<Runnable> callbacks = new java.util.concurrent.ConcurrentLinkedQueue<>();
    public Handler(Looper l) { }
    public boolean post(Runnable r) { if (hold) callbacks.add(r); else r.run(); return true; }
    public static int pending() { return callbacks.size(); }
    public static void release() { hold = false; Runnable r; while ((r = callbacks.poll()) != null) r.run(); }
}
