package android.system;
import android.os.ParcelFileDescriptor;
import java.io.FileDescriptor;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
public final class Os {
    public static int failAfter = -1;
    public static long preadBytes;
    public static long lseek(FileDescriptor fd, long offset, int whence) throws IOException {
        if (whence != OsConstants.SEEK_END) throw new IOException("unsupported seek");
        RandomAccessFile file = ParcelFileDescriptor.file(fd);
        long pos = file.length() + offset; file.seek(pos); return pos;
    }
    public static int pread(FileDescriptor fd, byte[] data, int start, int count, long pos) throws IOException {
        int n = ParcelFileDescriptor.file(fd).getChannel().read(ByteBuffer.wrap(data, start, count), pos);
        if (n > 0) preadBytes += n; return n;
    }
    public static int write(FileDescriptor fd, byte[] data, int start, int count) throws IOException {
        if (failAfter == 0) { failAfter = -1; throw new IOException("injected partial write"); }
        if (failAfter > 0) { count = Math.min(count, failAfter); failAfter -= count; }
        ParcelFileDescriptor.file(fd).write(data, start, count); return count;
    }
}
