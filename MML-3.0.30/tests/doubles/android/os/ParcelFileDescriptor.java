package android.os;
import java.io.File;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.IdentityHashMap;
public final class ParcelFileDescriptor implements AutoCloseable {
    private static final IdentityHashMap<FileDescriptor, RandomAccessFile> files = new IdentityHashMap<>();
    private final RandomAccessFile file;
    private final FileDescriptor fd;
    public ParcelFileDescriptor(File path, String mode) throws IOException {
        file = new RandomAccessFile(path, mode); fd = file.getFD(); files.put(fd, file);
    }
    public static RandomAccessFile file(FileDescriptor fd) throws IOException {
        RandomAccessFile f = files.get(fd);
        if (f == null) throw new IOException("closed descriptor");
        return f;
    }
    public static int openCount() { return files.size(); }
    public FileDescriptor getFileDescriptor() { return fd; }
    public long getStatSize() throws IOException { return file.length(); }
    public void close() throws IOException { files.remove(fd); file.close(); }
    public static final class AutoCloseInputStream extends FileInputStream {
        private final ParcelFileDescriptor pfd;
        public AutoCloseInputStream(ParcelFileDescriptor pfd) { super(pfd.fd); this.pfd = pfd; }
        @Override public void close() throws IOException { try { super.close(); } finally { pfd.close(); } }
    }
}
