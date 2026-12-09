package android.content;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract.Document;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
/** Minimal local SAF double. Uses actual host files, not Android's provider. */
public final class ContentResolver {
    public boolean failDelete, failCreate, omitSize, failList, failFileQuery, emptyFileQuery;
    public int listings, deletes, creates, opens, createAttempts, listedRows, queries;
    private File path(Uri uri) { String p = uri.getPath(); return new File(p.substring(p.indexOf('/', 1) + 1)); }
    public Cursor query(Uri uri, String[] columns, String a, String[] b, String c) {
        queries++; File f = path(uri); List<Object[]> rows = new ArrayList<>();
        if (uri.getPath().startsWith("/children/")) {
            listings++;
            if (failList) return null;
            File[] list = f.listFiles(); if (list == null) return null;
            for (File file : list) { rows.add(row(file, columns)); listedRows++; }
        } else {
            if (failFileQuery) return null;
            if (!emptyFileQuery && f.exists()) rows.add(row(f, columns));
        }
        return new Cursor(rows);
    }
    private Object[] row(File f, String[] columns) {
        Object[] row = new Object[columns.length];
        for (int i = 0; i < columns.length; i++) {
            switch (columns[i]) {
                case Document.COLUMN_DOCUMENT_ID: row[i] = f.getAbsolutePath(); break;
                case Document.COLUMN_DISPLAY_NAME: row[i] = f.getName(); break;
                case Document.COLUMN_MIME_TYPE: row[i] = f.isDirectory() ? Document.MIME_TYPE_DIR : "text/plain"; break;
                case Document.COLUMN_SIZE: row[i] = omitSize ? null : Long.valueOf(f.length()); break;
            }
        }
        return row;
    }
    public ParcelFileDescriptor openFileDescriptor(Uri u, String mode) throws IOException {
        File f = path(u); if (!f.isFile()) throw new FileNotFoundException(f.toString());
        opens++; return new ParcelFileDescriptor(f, mode);
    }
    public Uri create(Uri parent, String name) throws IOException {
        createAttempts++; if (failCreate) throw new IOException("injected create failure");
        File f = new File(path(parent), name); Files.createFile(f.toPath()); creates++;
        return Uri.forPath("/document/" + f.getAbsolutePath());
    }
    public boolean delete(Uri u) throws IOException {
        if (failDelete) return false;
        Files.delete(path(u).toPath()); deletes++; return true;
    }
}
