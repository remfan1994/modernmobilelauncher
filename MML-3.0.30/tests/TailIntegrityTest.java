package vip.thatiam.mml3;

import android.content.Context;
import android.net.Uri;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.stream.Collectors;

/** Reproduce same-size edits to active files and malformed archive records. */
public final class TailIntegrityTest {
    private static int checks, failures;
    private static void check(boolean ok, String why) {
        checks++;
        if (!ok) { failures++; System.out.println("FAIL: " + why); }
    }
    private static String folder(Path p) { return Uri.forPath("/tree/" + p.toAbsolutePath()).toString(); }
    private static final String TIME = "2026-11-28T12:00:00-08:00";
    private static LogRecord row(String title, String body) { return new LogRecord(TIME, LogRecord.NOTIFICATION, "app", title, body); }
    private static void tail(Path dir, int total) throws Exception {
        Context c = new Context(); LogStore store = new LogStore(c);
        Retention.Limits l = new Retention.Limits(64,64,total);
        String f = folder(dir);
        store.append(f,l,row("first","old content")); store.flush();
        String saved = store.page(false).previousFile;
        Path file = dir.resolve(saved);
        byte[] original = Files.readAllBytes(file);
        // An unchanged segment is still reused, without creating another file.
        store.append(f,l,row("second","last record")); store.flush();
        check(store.page(false).previousFile.equals(saved), "unchanged active file reused (total="+total+")");
        byte[] before = Files.readAllBytes(file);
        check(Arrays.equals(original, Arrays.copyOf(before, original.length)), "ordinary save preserves original bytes");
        // Edit the last record without changing the byte count or final newline.
        byte[] edited = new String(before, StandardCharsets.UTF_8).replace("last record", "lost record").getBytes(StandardCharsets.UTF_8);
        check(edited.length == before.length && edited[edited.length-1] == '\n' && !Arrays.equals(edited,before), "same-size edit fixture");
        Files.write(file,edited);
        store.append(f,l,row("third","new pending record"));
        long pending = store.pendingBytes(); boolean failed = false;
        try { store.flush(); } catch (Exception expected) { failed = true; }
        check(failed,"same-size tail change is reported, total="+total);
        check(store.pendingBytes()==pending && store.page(false).rows.size()==1,"unsaved row retained after edit");
        check(Arrays.equals(edited,Files.readAllBytes(file)),"edited segment left untouched");
        store.flush();
        String next = store.page(false).previousFile;
        check(!next.equals(saved) && store.pendingBytes()==0,"retry saves in a fresh segment");
        check(Arrays.equals(edited,Files.readAllBytes(file)),"retry still leaves edited segment unchanged");
        if (!next.equals(saved)) {
            byte[] data = Files.readAllBytes(dir.resolve(next));
            check(Arrays.equals(data,row("third","new pending record").bytes()),"exact pending record written once");
        } else check(false,"exact pending record written once");
        check(android.os.ParcelFileDescriptor.openCount()==0 && android.database.Cursor.openCount()==0,"handles released");
    }
    private static void archive(Path dir) throws Exception {
        String prefix=TIME+"\tNOTIFICATION\tapp\tTitle\t";
        check(LogRecord.parse(prefix+"bad\\")==null,"dangling escape rejected");
        check(LogRecord.parse(prefix+"bad\rtext")==null,"raw carriage return rejected");
        check(LogRecord.parse(prefix+"bad\u0000text")==null,"raw NUL rejected");
        LogRecord valid=row("Valid","literal slash \\ and newline\n\t");
        String line = new String(valid.bytes(),StandardCharsets.UTF_8);
        LogRecord parsed=LogRecord.parse(line.substring(0,line.length()-1));
        check(parsed!=null && parsed.body.equals(valid.body),"escaped controls and literal slash still round-trip");
        String old=Retention.fileName("MML3-session-2020-01-01_00-00-00.000Z",1);
        String bad=Retention.fileName("MML3-session-2021-01-01_00-00-00.000Z",1);
        Files.write(dir.resolve(old),valid.bytes());
        Files.write(dir.resolve(bad),(prefix+"bad\\\n").getBytes(StandardCharsets.UTF_8));
        LogStore s = new LogStore(new Context());
        s.applyLimits(folder(dir),new Retention.Limits(64,64,0)); s.refreshPreviousFile();
        check(s.page(false).previousFile.equals(old),"malformed newer archive does not hide valid older archive");
        check(Files.exists(dir.resolve(bad)),"archive inspection does not delete malformed file");
    }
    public static void main(String[] args) throws Exception {
        Path root=Files.createTempDirectory("mml-tail-integrity");
        try {
            tail(Files.createDirectory(root.resolve("unlimited")),0);
            tail(Files.createDirectory(root.resolve("finite")),1);
            archive(Files.createDirectory(root.resolve("archive")));
            if(failures!=0) throw new AssertionError(failures+" failures in "+checks+" checks");
            System.out.println("PASS: active tail integrity and strict archive recognition: "+checks+" checks.");
        } finally {
            try(java.util.stream.Stream<Path> p=Files.walk(root)) {
                for(Path file:p.sorted(Comparator.reverseOrder()).collect(Collectors.toList())) Files.deleteIfExists(file);
            }
        }
    }
}
