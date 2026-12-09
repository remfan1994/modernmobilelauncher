package android.content;
public final class IntentFilter {
    private final java.util.HashSet<String> actions = new java.util.HashSet<>();
    public IntentFilter(String action) { addAction(action); }
    public void addAction(String action) { actions.add(action); }
    public boolean hasAction(String action) { return actions.contains(action); }
}
