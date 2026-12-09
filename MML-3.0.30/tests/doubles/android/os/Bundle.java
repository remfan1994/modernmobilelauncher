package android.os;
public final class Bundle implements Parcelable {
    private final java.util.HashMap<String,Object> data = new java.util.HashMap<>();
    public void putCharSequence(String key, CharSequence value) { data.put(key,value); }
    public void putCharSequenceArray(String key, CharSequence[] value) { data.put(key,value); }
    public boolean containsKey(String key) { return data.containsKey(key); }
    public void putParcelableArray(String key, Parcelable[] value) { data.put(key,value); }
    public Parcelable[] getParcelableArray(String key) { return (Parcelable[])data.get(key); }
    public void putParcelable(String key, Parcelable value) { data.put(key,value); }
    public <T extends Parcelable> T getParcelable(String key, Class<T> type) { return type.cast(data.get(key)); }
    public void putLong(String key,long value) { data.put(key,value); }
    public long getLong(String key) { return (Long)data.get(key); }
    public CharSequence getCharSequence(String key) { return (CharSequence)data.get(key); }
    public CharSequence[] getCharSequenceArray(String key) { return (CharSequence[])data.get(key); }
}
