package android.net;
import java.net.URI;
public final class Uri {
    private final URI value;
    private Uri(URI value) { this.value = value; }
    public static Uri fromParts(String scheme, String part, String fragment) {
        try { return new Uri(new URI(scheme, part, fragment)); }
        catch (Exception e) { throw new IllegalArgumentException(e); }
    }
    public static Uri parse(String value) { return new Uri(URI.create(value)); }
    public static Uri forPath(String path) {
        try { return new Uri(new URI("content", "com.android.externalstorage.documents", path, null)); }
        catch (Exception e) { throw new IllegalArgumentException(e); }
    }
    public String getAuthority() { return value.getAuthority(); }
    public String getPath() { return value.getPath(); }
    public String getScheme() { return value.getScheme(); }
    public String getSchemeSpecificPart() { return value.getSchemeSpecificPart(); }
    @Override public boolean equals(Object o) { return o instanceof Uri && value.equals(((Uri)o).value); }
    @Override public int hashCode() { return value.hashCode(); }
    public String toString() { return value.toString(); }
}
