package android.content;
public abstract class BroadcastReceiver {
    PendingResult lastResult;
    public static final class PendingResult {
        private final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        public void finish() { done.countDown(); }
        public boolean await() throws InterruptedException { return done.await(5, java.util.concurrent.TimeUnit.SECONDS); }
    }
    public PendingResult pendingResult() { return lastResult; }
    public PendingResult goAsync() { return lastResult = new PendingResult(); }
    public abstract void onReceive(Context context, Intent intent);
}
