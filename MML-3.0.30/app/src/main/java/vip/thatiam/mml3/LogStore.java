package vip.thatiam.mml3;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.provider.DocumentsContract;
import android.system.Os;
import android.system.OsConstants;
import java.io.ByteArrayOutputStream;
import java.io.FileDescriptor;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/** The unsaved Home log is the only live log. The serial worker owns it. */
final class LogStore {
    static final class Row {
        final String session;
        final long sequence, memory;
        final LogRecord record;
        Row(String session, long sequence, LogRecord record) {
            this.session = session; this.sequence = sequence; this.record = record;
            this.memory = memoryCost(record);
        }
        String tag() { return session + ":" + sequence; }
    }
    static final class Page {
        final ArrayList<Row> rows = new ArrayList<>();
        final String previousFile, archiveFooter;
        Page(String previousFile, boolean archiveUnavailable) {
            this.previousFile = previousFile;
            archiveFooter = archiveUnavailable ? "Previous log filename unavailable. Check the log directory."
                    : previousFile.isEmpty() ? "" : "Previous saved log:\n" + previousFile;
        }
        // Newest-first rows. If the reader's old row was removed or spilled,
        // prefer the next older surviving row or the archive boundary, not
        // the newest event. The caller keeps its pixel offset only on an exact match.
        int positionFor(Row anchor) {
            int exact = rows.indexOf(anchor);
            if (exact >= 0) return exact;
            if (anchor == null) return 0;
            for (int i = 0; i < rows.size(); i++) {
                Row row = rows.get(i);
                if (row.session.equals(anchor.session) && row.sequence < anchor.sequence) return i;
            }
            return !archiveFooter.isEmpty() ? rows.size() : Math.max(0, rows.size() - 1);
        }
    }
    private static final class Document {
        final Uri uri;
        long bytes;
        Document(Uri uri, long bytes) { this.uri = uri; this.bytes = bytes; }
    }
    private final ContentResolver resolver;
    private final ArrayDeque<Row> pending = new ArrayDeque<>();
    private final String session = Retention.sessionName(Instant.now());
    private final String identity = UUID.randomUUID().toString(); // reminder identity, not log data
    private String folder, activeName;
    private String previousFile = "", lastSavedName = "";
    // Metadata of the last verified/saved reference. Only compare it during
    // existing directory scans, so ordinary appends still perform no I/O.
    private long previousBytes = -1;
    private Uri previousUri;
    private boolean archiveUnavailable;
    private Uri activeUri;
    // Keep only the length and digest of the last completed record in the
    // append target. No archive index, persistent checksum or full-file scan.
    private final MessageDigest tailDigest = sha256();
    private byte[] expectedTail;
    private int tailBytes;
    private static MessageDigest sha256() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException e) { throw new AssertionError(e); }
    }
    private Retention.Limits policy;
    private long memory, sequence, segment, knownBytes, revision;
    // A failed save should not become one storage operation per incoming event.
    private static final long SAVE_RETRY_MS = 5000;
    private long retryAfter;
    private boolean trimPending;
    LogStore(Context context) { resolver = context.getContentResolver(); }
    static Retention.Limits limits(SharedPreferences p) {
        return new Retention.Limits(p.getInt("memory_kib", Retention.DEFAULT_MEMORY_KIB),
                p.getInt("file_kib", Retention.DEFAULT_FILE_KIB),
                p.getInt("total_mib", Retention.DEFAULT_TOTAL_MIB));
    }
    // A conservative accounting charge, not an exact ART heap measurement.
    // Includes UTF-16 character storage and allowance for objects and references.
    static long memoryCost(LogRecord r) {
        return 512L + 2L * (r.time.length() + r.kind.length() + r.pkg.length() + r.title.length() + r.body.length() + r.notificationKey.length());
    }
    long pendingBytes() { return memory; }
    long revision() { return revision; }
    static boolean localTree(Uri tree) {
        return tree != null && "com.android.externalstorage.documents".equals(tree.getAuthority())
                && DocumentsContract.isTreeUri(tree);
    }
    private static Uri tree(String folder) throws IOException {
        if (folder == null || folder.isEmpty()) throw new IOException("Choose a log directory in Settings");
        Uri tree = Uri.parse(folder);
        if (!localTree(tree)) throw new IOException("Select a local storage directory");
        return tree;
    }
    private void select(String nextFolder, Retention.Limits nextPolicy, boolean automatic) throws Exception {
        boolean folderChanged = !nextFolder.equals(folder);
        if (folderChanged) {
            tree(nextFolder);
            // Never send pending records to another directory. An empty buffer need
            // not retain a failed retention operation in a directory we are leaving.
            if (!pending.isEmpty()) {
                if (automatic) flushAutomatically(); else flush();
            }
            folder = nextFolder; closeSegment(); trimPending = false; retryAfter = 0;
            lastSavedName = "";
            rememberPrevious("", false, null);
        }
        // A setting can reach an append before its explicit apply command was
        // admitted. Remember a new finite total limit even if all live rows
        // are deleted before the next save. Do not scan the disk on every input.
        if (nextPolicy.totalMib == 0) trimPending = false;
        else if (folderChanged || policy == null || policy.totalMib != nextPolicy.totalMib)
            trimPending = true;
        policy = nextPolicy;
    }
    /** Spill only the oldest rows needed to make room. Failed writes do not evict unsaved records. */
    void append(String folder, Retention.Limits limits, LogRecord record) throws Exception {
        select(folder, limits, true);
        long cost = memoryCost(record);
        if (cost > limits.memoryBytes()) throw new IOException("Entry exceeds memory budget");
        if (memory > limits.memoryBytes() - cost) flushAutomatically(limits.memoryBytes() - cost);
        pending.addLast(new Row(identity, ++sequence, record));
        memory += cost; revision++;
    }
    Page page(boolean notificationsOnly) {
        Page page = new Page(previousFile, archiveUnavailable);
        Iterator<Row> newest = pending.descendingIterator();
        while (newest.hasNext()) {
            Row row = newest.next();
            if (row.record.visibleIn(notificationsOnly)) page.rows.add(row);
        }
        return page;
    }
    // Only delete the exact live ordinary row. No rewrite of saved files,
    // no source notification dismissal, and no deletion of session markers.
    boolean deleteEntry(Row selected) {
        if (selected == null || !selected.record.canDelete()) return false;
        Iterator<Row> it = pending.iterator();
        while (it.hasNext()) {
            Row row = it.next();
            if (row == selected) {
                it.remove(); memory -= row.memory; revision++;
                return true;
            }
        }
        return false;
    }
    private TreeMap<String, Document> files(Uri tree) throws Exception {
        TreeMap<String, Document> result = new TreeMap<>();
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
        String[] columns = {DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE};
        try (Cursor cursor = resolver.query(children, columns, null, null, null)) {
            if (cursor == null) throw new IOException("Cannot list the log directory");
            while (cursor.moveToNext()) {
                String name = cursor.getString(1);
                if (!Retention.managed(name) || DocumentsContract.Document.MIME_TYPE_DIR.equals(cursor.getString(2))) continue;
                Uri file = DocumentsContract.buildDocumentUriUsingTree(tree, cursor.getString(0));
                long bytes = cursor.isNull(3) ? -1 : cursor.getLong(3);
                if (bytes < 0) try (ParcelFileDescriptor fd = descriptor(file, "r")) { bytes = fd.getStatSize(); }
                if (bytes < 0 || result.put(name, new Document(file, bytes)) != null)
                    throw new IOException("Unknown size or duplicate log file: " + name);
            }
        }
        return result;
    }
    // A filename is a display reference, never a log entry or an append target.
    private void rememberPrevious(String name, boolean unavailable, Document document) {
        if (!name.equals(previousFile) || unavailable != archiveUnavailable) {
            previousFile = name; archiveUnavailable = unavailable; revision++;
        }
        previousBytes = document == null ? -1 : document.bytes;
        previousUri = document == null ? null : document.uri;
    }
    // Discover once when Home is opened/resumed, not on every notification.
    // Use the same folder as the live buffer (including after a failed switch).
    void refreshPreviousFile() {
        if (folder == null) return;
        try { discoverPrevious(files(tree(folder))); }
        catch (Exception e) { rememberPrevious("", true, null); }
    }
    private void discoverPrevious(TreeMap<String, Document> list) {
        try {
            // Prefer the last actual successful save in this process when it
            // still exists; otherwise current-session files precede older ones.
            Document known = list.get(lastSavedName);
            if (known != null && completeRecord(known)) {
                rememberPrevious(lastSavedName, false, known); return;
            }
            // A merely discovered historical reference must not block a newer
            // historical file on the next explicit Home inspection.
            String rejectedSavedName = lastSavedName;
            lastSavedName = "";
            String prefix = session + "-";
            for (int pass = 0; pass < 2; pass++) {
                for (Map.Entry<String, Document> entry : list.descendingMap().entrySet()) {
                    if (entry.getKey().equals(rejectedSavedName) || entry.getKey().startsWith(prefix) != (pass == 0)) continue;
                    if (completeRecord(entry.getValue())) {
                        rememberPrevious(entry.getKey(), false, entry.getValue()); return;
                    }
                }
            }
            rememberPrevious("", false, null);
        } catch (Exception e) { rememberPrevious("", true, null); }
    }
    // A newline alone does not identify a valid saved record. Inspect at most
    // 64 KiB per candidate (larger than any normally encoded record), stopping
    // at the first parseable complete line. Never modify a candidate here.
    private boolean completeRecord(Document d) throws Exception {
        if (d.bytes <= 0) return false;
        try (ParcelFileDescriptor pfd = descriptor(d.uri, "r")) {
            FileDescriptor fd = pfd.getFileDescriptor();
            long limit = Math.min(d.bytes, 65536L);
            byte[] block = new byte[4096];
            ByteArrayOutputStream line = new ByteArrayOutputStream();
            for (long offset = 0; offset < limit;) {
                int n = Os.pread(fd, block, 0, (int)Math.min(block.length, limit - offset), offset);
                if (n <= 0) throw new IOException("Cannot inspect previous log file");
                for (int i = 0; i < n; i++) {
                    if (block[i] != '\n') { line.write(block[i]); continue; }
                    if (line.size() != 0) {
                        try {
                            String text = StandardCharsets.UTF_8.newDecoder()
                                    .decode(ByteBuffer.wrap(line.toByteArray())).toString();
                            if (LogRecord.parse(text) != null) return true;
                        } catch (CharacterCodingException ignored) { /* malformed UTF-8 */ }
                    }
                    line.reset();
                }
                offset += n;
            }
            return false;
        }
    }
    // Existing directory scans can invalidate a cached filename. Resolve its
    // replacement from that same listing rather than starting another scan.
    private void reconcilePrevious(TreeMap<String, Document> list) {
        if (previousFile.isEmpty()) {
            // A successful scan can recover a previously unavailable reference
            // or find the archive of a newly selected folder.
            if (archiveUnavailable || !list.isEmpty()) discoverPrevious(list);
            return;
        }
        Document d = list.get(previousFile);
        if (d == null || d.bytes != previousBytes || !d.uri.equals(previousUri)) discoverPrevious(list);
    }
    private ParcelFileDescriptor descriptor(Uri uri, String mode) throws IOException {
        ParcelFileDescriptor fd = resolver.openFileDescriptor(uri, mode);
        if (fd == null) throw new IOException("Cannot open log file");
        return fd;
    }
    private Document create(Uri tree, TreeMap<String, Document> list) throws Exception {
        // A previous process can have the same millisecond timestamp (for
        // example after a clock correction). Never fill a hole below one of
        // its surviving segments: discovery and retention sort by filename.
        // Use the existing complete listing, not an extra storage operation.
        String prefix = session + "-";
        String highest = list.floorKey(prefix + "99999999.log.txt");
        long next = segment + 1;
        if (highest != null && highest.startsWith(prefix)) {
            long existing = Long.parseLong(highest.substring(prefix.length(), prefix.length() + 8));
            next = Math.max(next, existing + 1);
        }
        // Do not poison the process counter if a preexisting maximum-numbered
        // file prevents allocation. The user can move it away and retry.
        String name = Retention.fileName(session, next);
        segment = next;
        Uri parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
        Uri file = DocumentsContract.createDocument(resolver, parent, "text/plain", name);
        if (file == null) throw new IOException("Cannot create " + name);
        // Remember this candidate even if the verification query temporarily
        // fails. A subsequent save must revalidate its name, URI and zero size.
        // Otherwise a failing provider can create a new empty file on every retry.
        closeSegment();
        activeName = name; activeUri = file;
        try (Cursor c = resolver.query(file, new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null)) {
            if (c == null || !c.moveToFirst()) throw new IOException("Cannot verify the created log file");
            if (!name.equals(c.getString(0))) {
                closeSegment();
                throw new IOException("Unexpected filename created; inspect the selected folder");
            }
        }
        Document d = new Document(file, 0);
        list.put(name, d);
        return d;
    }
    private static long size(TreeMap<String, Document> list) throws IOException {
        long total = 0;
        for (Document d : list.values()) {
            if (Long.MAX_VALUE - total < d.bytes) throw new IOException("Log directory size overflow");
            total += d.bytes;
        }
        return total;
    }
    /** Remove only our oldest closed files. Called on a flush or explicit limit change. */
    private long trim(TreeMap<String, Document> list, long total) throws Exception {
        if (total <= policy.totalBytes()) return total;
        // A clock correction can give this process an earlier timestamp than
        // archives from previous processes. Prefer those older sessions before
        // expiring any of our own closed segments. Within either group retain
        // the existing filename ordering. No additional index or disk scan.
        String prefix = session + "-";
        for (int pass = 0; pass < 2 && total > policy.totalBytes(); pass++) {
            Iterator<Map.Entry<String, Document>> it = list.entrySet().iterator();
            while (total > policy.totalBytes() && it.hasNext()) {
                Map.Entry<String, Document> e = it.next();
                if (e.getKey().equals(activeName) || e.getKey().startsWith(prefix) != (pass == 1)) continue;
                if (!DocumentsContract.deleteDocument(resolver, e.getValue().uri))
                    throw new IOException("Cannot expire oldest log: " + e.getKey());
                total -= e.getValue().bytes; it.remove();
                if (e.getKey().equals(previousFile)) discoverPrevious(list);
            }
        }
        if (total > policy.totalBytes()) throw new IOException("Cannot enforce total log limit");
        return total;
    }
    private void closeSegment() {
        activeName = null; activeUri = null; knownBytes = 0;
        expectedTail = null; tailBytes = 0;
    }
    private boolean tailMatches(FileDescriptor fd, long end) throws Exception {
        if (expectedTail == null || tailBytes <= 0 || tailBytes > end) return false;
        byte[] block = new byte[Math.min(tailBytes, 4096)];
        tailDigest.reset();
        for (int read = 0; read < tailBytes;) {
            int n = Os.pread(fd, block, 0, Math.min(block.length, tailBytes - read), end - tailBytes + read);
            if (n <= 0) throw new IOException("Cannot inspect active log tail");
            tailDigest.update(block, 0, n);
            read += n;
        }
        return Arrays.equals(expectedTail, tailDigest.digest());
    }
    // With unlimited retention, the existing append target is all we need to
    // inspect. Still enumerate on creation to avoid filename collisions.
    private TreeMap<String, Document> activeFile() throws Exception {
        TreeMap<String, Document> result = new TreeMap<>();
        if (activeUri == null) return result;
        String[] columns = {DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_SIZE, DocumentsContract.Document.COLUMN_MIME_TYPE};
        try (Cursor c = resolver.query(activeUri, columns, null, null, null)) {
            if (c == null) throw new IOException("Cannot inspect the active log file");
            if (c.moveToFirst() && activeName.equals(c.getString(0))
                    && !DocumentsContract.Document.MIME_TYPE_DIR.equals(c.getString(2))) {
                long bytes = c.isNull(1) ? -1 : c.getLong(1);
                if (bytes < 0) try (ParcelFileDescriptor fd = descriptor(activeUri, "r")) { bytes = fd.getStatSize(); }
                if (bytes < 0) throw new IOException("Unknown size of active log file");
                result.put(activeName, new Document(activeUri, bytes));
            }
        }
        return result;
    }
    private void validateActive(TreeMap<String, Document> list) {
        Document d = activeName == null ? null : list.get(activeName);
        if (d == null || !d.uri.equals(activeUri) || d.bytes != knownBytes || d.bytes >= policy.fileBytes()) closeSegment();
    }
    void applyLimits(String requestedFolder, Retention.Limits limits) throws Exception {
        if (requestedFolder.isEmpty()) return;
        select(requestedFolder, limits, false);
        if (memory > limits.memoryBytes()) { flushTo(limits.memoryBytes()); return; }
        if (limits.totalMib == 0) { trimPending = false; retryAfter = 0; return; }
        // Keep an explicit finite-limit request retryable even if listing or
        // sizing fails before enforceTotal gets a chance to run.
        trimPending = true;
        TreeMap<String, Document> list = files(tree(folder));
        reconcilePrevious(list);
        validateActive(list);
        enforceTotal(list, size(list));
        retryAfter = 0;
    }
    private long enforceTotal(TreeMap<String, Document> list, long total) throws Exception {
        trimPending = total > policy.totalBytes();
        long retained = trim(list, total);
        trimPending = false;
        return retained;
    }
    private void flushAutomatically() throws Exception { flushAutomatically(0); }
    private void flushAutomatically(long keepBytes) throws Exception {
        if (SystemClock.elapsedRealtime() < retryAfter)
            throw new IOException("Automatic log save deferred after storage failure");
        flushTo(keepBytes);
    }
    /** A manual or shutdown save reconciles the latest admitted preference snapshot.
     * Folder changes still save the old batch under its original policy first. */
    void saveConfigured(String requestedFolder, Retention.Limits limits) throws Exception {
        if (!requestedFolder.isEmpty()) {
            // Preserve the old explicit Save behavior even if a newly requested
            // folder is invalid. Finish the original batch before validating it.
            if (!requestedFolder.equals(folder) && !pending.isEmpty()) flush();
            select(requestedFolder, limits, false);
        }
        flush();
    }
    /** No timer, mirror, checkpoint or tail reading. Explicit saves bypass the retry delay. */
    void flush() throws Exception { flushTo(0); }
    private void flushTo(long keepBytes) throws Exception {
        try { savePending(keepBytes); retryAfter = 0; }
        catch (Exception e) {
            // A finite-cap save may fail even before the directory is listed.
            // Keep the unfinished retention operation retryable if the user
            // deletes the remaining live rows before the next explicit Save.
            if (policy != null && policy.totalMib != 0) trimPending = true;
            retryAfter = SystemClock.elapsedRealtime() + SAVE_RETRY_MS;
            throw e;
        }
    }
    private void savePending(long keepBytes) throws Exception {
        if (memory <= keepBytes && !trimPending) return;
        Uri tree = tree(folder);
        boolean listed = policy.totalMib != 0 || activeUri == null;
        TreeMap<String, Document> list = listed ? files(tree) : activeFile();
        if (!listed && list.isEmpty()) {
            // A missing single-document result is not proof that the file is
            // gone. Check the directory before abandoning the candidate.
            list = files(tree); listed = true;
        }
        if (listed) reconcilePrevious(list);
        validateActive(list);
        long total = enforceTotal(list, size(list));
        byte[] line = memory <= keepBytes ? null : pending.peekFirst().record.bytes();
        while (memory > keepBytes) {
            if (line.length > policy.fileBytes()) throw new IOException("Entry exceeds file limit");
            Document d = activeName == null ? null : list.get(activeName);
            if (d == null || d.bytes > policy.fileBytes() - line.length) {
                if (!listed) { list = files(tree); listed = true; reconcilePrevious(list); }
                d = create(tree, list);
            }
            // On each batch, verify that the append target still matches what we wrote.
            try (ParcelFileDescriptor pfd = descriptor(d.uri, "rw")) {
                FileDescriptor fd = pfd.getFileDescriptor();
                long end = Os.lseek(fd, 0, OsConstants.SEEK_END);
                if (end != d.bytes) {
                    closeSegment();
                    throw new IOException("Log file changed during save");
                }
                if (end > 0 && !tailMatches(fd, end)) {
                    closeSegment();
                    throw new IOException("Log file changed or has incomplete last record");
                }
                byte[] lastWritten = null;
                try {
                    while (memory > keepBytes && d.bytes <= policy.fileBytes() - line.length) {
                        write(fd, line);
                        lastWritten = line;
                        d.bytes += line.length; knownBytes = d.bytes; total += line.length;
                        memory -= pending.removeFirst().memory; revision++; // completed record only
                        lastSavedName = activeName;
                        rememberPrevious(activeName, false, d);
                        if (memory <= keepBytes) break;
                        line = pending.peekFirst().record.bytes();
                    }
                } finally {
                    // One digest per batch, including a batch that wrote some
                    // complete rows before a later partial or failed write.
                    if (lastWritten != null) {
                        tailDigest.reset();
                        expectedTail = tailDigest.digest(lastWritten);
                        tailBytes = lastWritten.length;
                    }
                }
            } catch (Exception e) {
                // Keep pending records and the expected size of the candidate.
                // Retry an unchanged file after a no-progress failure, instead
                // of leaking empty segments. A changed size or torn tail is
                // rejected by validation before the next append.
                if (policy.totalMib != 0) trimPending = true; // partial bytes may need expiry
                throw e;
            }
            total = enforceTotal(list, total);
        }
    }
    private static void write(FileDescriptor fd, byte[] bytes) throws Exception {
        int done = 0;
        while (done < bytes.length) {
            int n = Os.write(fd, bytes, done, bytes.length - done);
            if (n <= 0) throw new IOException("Log write made no progress");
            done += n;
        }
    }
}
