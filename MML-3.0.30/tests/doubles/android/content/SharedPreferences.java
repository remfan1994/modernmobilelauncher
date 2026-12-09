package android.content;
import java.util.concurrent.ConcurrentHashMap;
public final class SharedPreferences {
    private final ConcurrentHashMap<String, String> map = new ConcurrentHashMap<>();
    public String getString(String key, String fallback) { return map.getOrDefault(key, fallback); }
    public int getInt(String key, int fallback) { return Integer.parseInt(map.getOrDefault(key, Integer.toString(fallback))); }
    public boolean getBoolean(String key, boolean fallback) { return fallback; }
    public float getFloat(String key, float fallback) { return fallback; }
    public Editor edit() { return new Editor(); }
    public final class Editor {
        private final java.util.HashMap<String, String> changes = new java.util.HashMap<>();
        public Editor putString(String k, String v) { changes.put(k, v); return this; }
        public Editor putInt(String k, int v) { return putString(k, Integer.toString(v)); }
        public Editor remove(String k) { changes.put(k, null); return this; }
        public void apply() { changes.forEach((k, v) -> { if (v == null) map.remove(k); else map.put(k, v); }); }
    }
}
