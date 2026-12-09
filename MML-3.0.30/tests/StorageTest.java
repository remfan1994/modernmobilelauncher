package vip.thatiam.mml3;

import android.content.Context;
import android.content.ContentResolver;
import android.net.Uri;
import android.os.SystemClock;
import android.system.Os;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

/** Production storage, real host files, narrow Android SAF substitutes. */
public final class StorageTest {
    private static int checks;
    private static void check(boolean ok, String what) { checks++; if (!ok) throw new AssertionError(what); }
    private static String folder(Path p) { return Uri.forPath("/tree/" + p.toAbsolutePath()).toString(); }
    private static final String STAMP = "2026-11-25T15:57:43-08:00";
    private static String repeat(char c, int n) { char[] a = new char[n]; Arrays.fill(a,c); return new String(a); }
    private static LogRecord record(int i, int length) { return new LogRecord(STAMP, LogRecord.NOTIFICATION, "example.app", "event " + i, repeat('x', length)); }
    private static List<Path> files(Path p) throws Exception {
        try (java.util.stream.Stream<Path> stream = Files.list(p)) { return stream.filter(x -> Retention.managed(x.getFileName().toString())).sorted().collect(Collectors.toList()); }
    }
    private static List<String> lines(Path p) throws Exception {
        List<String> lines = new ArrayList<>();
        for (Path f : files(p)) lines.addAll(Files.readAllLines(f, StandardCharsets.UTF_8));
        return lines;
    }
    private static long size(Path p) throws Exception { long n = 0; for (Path f : files(p)) n += Files.size(f); return n; }
    private static void fail(Throwing t, String label) throws Exception {
        boolean failed = false; try { t.run(); } catch (Exception expected) { failed = true; }
        check(failed, label);
    }
    interface Throwing { void run() throws Exception; }
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("mml3-storage");
        try {
            basic(Files.createDirectory(root.resolve("basic")));
            deletion(Files.createDirectory(root.resolve("deletion")));
            scale(Files.createDirectory(root.resolve("scale")));
            expiry(Files.createDirectory(root.resolve("expiry")));
            faults(Files.createDirectory(root.resolve("faults")));
            switchFolder(Files.createDirectory(root.resolve("old")), Files.createDirectory(root.resolve("new")));
            System.out.println("PASS: byte budgets, batched files, session boundaries, retention and failure handling: " + checks + " assertions (real host files). ");
        } finally {
            try (java.util.stream.Stream<Path> stream = Files.walk(root)) {
                for (Path path : stream.sorted(Comparator.reverseOrder()).collect(Collectors.toList())) Files.deleteIfExists(path);
            }
        }
    }
    private static void basic(Path p) throws Exception {
        Context context = new Context(); ContentResolver io = context.getContentResolver();
        LogStore s = new LogStore(context); String f = folder(p);
        Retention.Limits l = new Retention.Limits(64,64,0);
        LogRecord r = new LogRecord(STAMP, LogRecord.SHARED,"","Shared text","line one\nUnicode \u4e2d\u6587 \ud83d\ude00\\\t");
        s.append(f,l,LogRecord.sessionStart()); s.append(f,l,r);
        check(s.pendingBytes() <= l.memoryBytes(),"memory charge bounded");
        check(io.listings == 0 && io.opens == 0 && io.creates == 0,"no disk work below threshold");
        check(s.page(true).rows.get(0).record == r,"RAM view newest first");
        check(s.page(false).rows.size() == 2,"both views include session and share");
        s.append(f,l,LogRecord.now(LogRecord.LAUNCH,"app","app",""));
        check(s.page(true).rows.size() == 2 && s.page(false).rows.size() == 3,"filter affects display only");
        check(io.listings == 0,"view does not list storage");
        s.flush();
        check(s.pendingBytes() == 0 && s.page(false).rows.isEmpty(),"successful flush releases RAM");
        check(io.listings == 1 && io.creates == 1 && io.opens == 1,"one listing/open/create for three records");
        List<Path> paths = files(p); check(paths.size() == 1,"one file");
        check(paths.get(0).getFileName().toString().startsWith("MML3-session-"),"session timestamp prefix");
        List<String> rows = lines(p); check(rows.size() == 3,"three saved lines");
        check(LogRecord.parse(rows.get(1)).body.equals(r.body),"Unicode, escaping roundtrip");
        byte[] original = Files.readAllBytes(paths.get(0));
        s.append(f,l,record(4,100)); s.flush();
        check(files(p).size() == 1 && lines(p).size() == 4,"later batch appends to same file");
        check(Arrays.equals(original, Arrays.copyOf(Files.readAllBytes(paths.get(0)), original.length)),"no rewrite of prior bytes");
        Path moved = p.resolve("user-backup.txt"); Files.move(paths.get(0), moved);
        byte[] saved = Files.readAllBytes(moved);
        s.append(f,l,record(5,100));
        check(io.listings == 1,"moving a file does not affect Home or cause I/O on RAM append");
        check(s.page(false).rows.size() == 1,"new log visible");
        s.flush();
        check(Arrays.equals(saved, Files.readAllBytes(moved)),"external moved file unchanged");
        check(lines(p).size() == 1,"new file instead of adopting old file");
        // New process never appends to a previous session's segment.
        byte[] previous = Files.readAllBytes(files(p).get(0)); Path old = files(p).get(0);
        LogStore next = new LogStore(context); next.append(f,l,record(6,100)); next.flush();
        check(files(p).size() == 2,"separate process file even in same millisecond");
        check(Arrays.equals(previous,Files.readAllBytes(old)),"closed session untouched");
    }
    private static void deletion(Path p) throws Exception {
        Context context = new Context(); ContentResolver io = context.getContentResolver();
        LogStore store = new LogStore(context); String f = folder(p);
        Retention.Limits limits = new Retention.Limits(64,64,0);
        store.append(f, limits, LogRecord.sessionStart());
        store.append(f, limits, record(1,100)); store.append(f, limits, record(1,100));
        List<LogStore.Row> rows = store.page(false).rows;
        LogStore.Row newest = rows.get(0), older = rows.get(1), session = rows.get(2);
        long bytes = store.pendingBytes(), revision = store.revision();
        check(store.deleteEntry(older), "exact duplicate row deleted");
        check(store.pendingBytes() == bytes - older.memory, "deletion releases memory charge");
        check(store.revision() == revision + 1, "deletion publishes one revision");
        check(store.page(false).rows.equals(Arrays.asList(newest, session)), "other duplicate and session survive");
        check(!store.deleteEntry(older) && !store.deleteEntry(session), "stale and session deletion refused");
        check(io.listings == 0 && io.opens == 0 && io.creates == 0, "live deletion performs no storage I/O");
        for (String kind : Arrays.asList(LogRecord.DEVICE, LogRecord.LAUNCH, LogRecord.SHARED)) {
            store.append(f, limits, LogRecord.now(kind, "", "test " + kind, ""));
            LogStore.Row ordinary = store.page(false).rows.get(0);
            long before = store.pendingBytes();
            check(store.deleteEntry(ordinary), "deletion of " + kind);
            check(store.pendingBytes() == before - ordinary.memory, "accounting after " + kind + " delete");
            check(!store.deleteEntry(ordinary), "stale " + kind + " delete refused");
        }
        check(store.page(false).rows.equals(Arrays.asList(newest, session)), "unrelated rows survive all ordinary deletions");
        store.flush();
        check(lines(p).size() == 2, "only remaining rows saved");
        byte[] saved = Files.readAllBytes(files(p).get(0));
        check(!store.deleteEntry(newest), "already archived row cannot be deleted");
        check(Arrays.equals(saved, Files.readAllBytes(files(p).get(0))), "archived bytes untouched");
        check(store.pendingBytes() == 0, "flush and delete do not corrupt memory accounting");
    }
    private static void scale(Path p) throws Exception {
        Context c = new Context(); ContentResolver io = c.getContentResolver(); LogStore s = new LogStore(c);
        Retention.Limits l = new Retention.Limits(256,64,0); String f = folder(p);
        long totalBytes = 0; int flushes = 0;
        int n = 10000;
        for (int i=0;i<n;i++) {
            LogRecord r = record(i, 300 + i % 500);
            long cost = LogStore.memoryCost(r);
            boolean full = s.pendingBytes() + cost > l.memoryBytes();
            int before = io.listings;
            if (full) flushes++;
            s.append(f,l,r); totalBytes += r.bytes().length;
            check(s.pendingBytes() <= l.memoryBytes(),"RAM limit at event " + i);
            check(io.listings - before <= (full ? 1 : 0),"directory listed only on overflow, at most once per save");
        }
        s.flush(); flushes++;
        check(io.listings <= flushes,"at most one listing per batch");
        check(s.pendingBytes() == 0,"final flush clears buffer");
        List<Path> paths = files(p); check(paths.size() > 1,"file-size rotation");
        for (Path path : paths) check(Files.size(path) <= l.fileBytes(),"file cap");
        List<String> rows = lines(p); check(rows.size() == n,"all 10000 records present");
        check(size(p) == totalBytes,"exact saved byte count");
        String prefix = paths.get(0).getFileName().toString().substring(0,paths.get(0).getFileName().toString().length()-16);
        for (Path path : paths) check(path.getFileName().toString().startsWith(prefix),"all segments same session timestamp");
        for (int i=0;i<n;i++) {
            LogRecord r = LogRecord.parse(rows.get(i));
            check(r != null && r.title.equals("event " + i),"all records parse in original order");
        }
        check(io.opens <= flushes + paths.size() + 1,"bounded descriptor opens per overflow save and rotation");
        System.out.println("  Scale: " + n + " events, " + flushes + " batches, " + io.listings + " directory listings, " + io.opens + " descriptor opens, " + paths.size() + " segments.");
    }
    private static void expiry(Path p) throws Exception {
        String f = folder(p); Context c = new Context(); LogStore s = new LogStore(c);
        Retention.Limits l = new Retention.Limits(64,64,1);
        Path legacy = p.resolve("MML3-000000000001-2026-11-25-0123456789abcdef0123456789abcdef.log.txt");
        Files.write(legacy, new byte[]{1,2,3}); Path other = p.resolve("personal.txt"); Files.write(other, new byte[]{5});
        for (int i=0;i<400;i++) {
            s.append(f,l,record(i,8192));
            check(size(p) <= l.totalBytes(),"managed directory bounded after successful batch");
        }
        s.flush(); check(size(p) <= l.totalBytes(),"total includes current file");
        List<String> rows = lines(p); check(rows.size() < 400 && rows.size() > 0,"old records expired");
        int first = 400 - rows.size();
        for (int i=0;i<rows.size();i++) check(LogRecord.parse(rows.get(i)).title.equals("event " + (first+i)),"retains contiguous newest records");
        check(Arrays.equals(Files.readAllBytes(legacy),new byte[]{1,2,3}) && Files.readAllBytes(other)[0] == 5,"older release and arbitrary files untouched");
        check(c.getContentResolver().deletes > 0,"retention executed");
        Retention.Limits unbounded = new Retention.Limits(64,0,0);
        LogStore fresh = new LogStore(c); int prior = c.getContentResolver().deletes;
        for (int i=0;i<40;i++) fresh.append(f,unbounded,record(i,8192));
        fresh.flush(); check(c.getContentResolver().deletes == prior,"unlimited total does not expire files");
        check(files(p).stream().anyMatch(path -> { try { return Files.size(path) > 65536; } catch(Exception e) { return false; } }),"unlimited file grows beyond 64KiB");
        fresh.applyLimits(f,l); check(size(p) <= l.totalBytes(),"lowering total cap takes effect");
    }
    private static void faults(Path p) throws Exception {
        Context c = new Context(); ContentResolver io = c.getContentResolver(); String f = folder(p);
        LogStore s = new LogStore(c); Retention.Limits l = new Retention.Limits(64,64,0);
        s.append(f,l,record(1,100)); s.append(f,l,record(2,100));
        long charge = s.pendingBytes(); io.failCreate = true;
        fail(s::flush,"create failure reported"); check(s.pendingBytes() == charge,"creation failure retains RAM");
        io.failCreate = false;
        Os.failAfter = record(1,100).bytes().length + 7;
        fail(s::flush,"partial write failure reported");
        check(s.page(false).rows.size() == 1 && s.page(false).rows.get(0).record.title.equals("event 2"),"only unwritten record retained");
        List<Path> list = files(p); byte[] partial = Files.readAllBytes(list.get(0));
        s.flush(); check(s.pendingBytes() == 0 && files(p).size() == 2,"retry starts fresh segment");
        check(Arrays.equals(partial, Files.readAllBytes(list.get(0))),"never append behind incomplete fragment");
        check(LogRecord.parse(Files.readAllLines(files(p).get(1)).get(0)).title.equals("event 2"),"pending record recovered without duplicate completed record");
        // Changing a file's size externally cannot cause an append to that changed file.
        Path changed = files(p).get(1); Files.write(changed, new byte[]{'x'},java.nio.file.StandardOpenOption.APPEND);
        byte[] before = Files.readAllBytes(changed); s.append(f,l,record(3,100)); s.flush();
        check(Arrays.equals(before,Files.readAllBytes(changed)),"externally modified file not appended");
        // Failed expiry must stop future saves from multiplying files indefinitely.
        Retention.Limits finite = new Retention.Limits(64,64,1);
        for (int i=0;i<400;i++) s.append(f,finite,record(100+i,8192));
        s.flush(); io.failDelete = true;
        boolean failed = false;
        for (int i=0;i<100;i++) {
            try { s.append(f,finite,record(1000+i,8192)); }
            catch(Exception expected) { failed = true; break; }
        }
        check(failed,"delete failure blocks overflowing input");
        check(s.pendingBytes() <= finite.memoryBytes(),"failure never grows RAM unbounded");
        int fileCount = files(p).size(); long oversized = size(p);
        int rejected = 0;
        for(int i=0;i<12;i++) {
            try { s.append(f,finite,record(2000+i,8192)); }
            catch (Exception expected) { rejected++; }
            check(s.pendingBytes() <= finite.memoryBytes(),"RAM stays bounded after failed expiry");
            check(files(p).size() == fileCount && size(p) == oversized,"no further storage growth while expiry fails");
        }
        check(rejected > 0,"further input rejected when remaining RAM fills");
        io.failDelete = false; s.flush();
        check(size(p) <= finite.totalBytes(),"expiry recovery");
    }
    private static void switchFolder(Path a, Path b) throws Exception {
        String fa = folder(a), fb = folder(b); Context c = new Context(); LogStore s = new LogStore(c);
        Retention.Limits old = new Retention.Limits(256,0,0), next = new Retention.Limits(64,64,1);
        for(int i=0;i<150;i++) s.append(fa,old,record(i,8192));
        long pending = s.pendingBytes(); check(pending > 0,"old folder has pending data");
        c.getContentResolver().failCreate = true;
        // Existing old active file might not need create; move it away to force it.
        Path prior = files(a).get(0); Files.move(prior,a.resolve("moved.txt"));
        fail(() -> s.append(fb,next,record(1000,20)),"failed folder switch reported");
        check(s.pendingBytes() == pending && files(b).isEmpty(),"old pending data not redirected or lost");
        c.getContentResolver().failCreate = false;
        SystemClock.now += 5000;
        s.append(fb,next,record(1000,20));
        check(s.page(false).rows.size() == 1,"new folder begins with new pending entry");
        s.flush(); check(lines(b).size() == 1 && LogRecord.parse(lines(b).get(0)).title.equals("event 1000"),"new data only in new folder");
        byte[] preserved = Files.readAllBytes(a.resolve("moved.txt"));
        check(preserved.length > 1048576,"old folder larger than new total limit, unaffected");
        for(String line: lines(a)) check(!LogRecord.parse(line).title.equals("event 1000"),"new event not written to old folder");
        s.applyLimits(fb,new Retention.Limits(64,64,0));
        check(Arrays.equals(preserved,Files.readAllBytes(a.resolve("moved.txt"))),"old folder untouched by new limits");
    }
}
