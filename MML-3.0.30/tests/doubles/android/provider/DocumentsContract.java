package android.provider;
import android.content.ContentResolver;
import android.net.Uri;
import java.io.IOException;
public final class DocumentsContract {
    public static final class Document {
        public static final String COLUMN_DOCUMENT_ID = "id", COLUMN_DISPLAY_NAME = "name", COLUMN_MIME_TYPE = "type", COLUMN_SIZE = "size", MIME_TYPE_DIR = "dir";
    }
    public static boolean isTreeUri(Uri u) { return u.getPath() != null && u.getPath().startsWith("/tree/"); }
    public static String getTreeDocumentId(Uri u) { return u.getPath().substring(6); }
    public static Uri buildChildDocumentsUriUsingTree(Uri tree, String id) { return Uri.forPath("/children/" + id); }
    public static Uri buildDocumentUriUsingTree(Uri tree, String id) { return Uri.forPath("/document/" + id); }
    public static Uri createDocument(ContentResolver r, Uri parent, String type, String name) throws IOException { return r.create(parent, name); }
    public static boolean deleteDocument(ContentResolver r, Uri doc) throws IOException { return r.delete(doc); }
}
