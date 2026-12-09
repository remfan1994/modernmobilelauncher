Modern Mobile Launcher (MML)
3.0.30 - persistent log reminders
=================================================================

BASELINE

MML 3.0.30 (versionCode 30030) restores persistent log reminders.
Notify saves the selected entry's title and text in MML's private storage.
An appointment pinned in November stays selected in December, even after
Android clears the shade or the original log row leaves the live buffer.
See the Notify/Unnotify instructions below and VERIFICATION.txt.

MML 3.0.29 (versionCode 30029) isolates malformed MessagingStyle items so
one unreadable message does not discard other readable messages in its array.
Failed partial message text and headings are rolled back before marking the
record incomplete. The conversation title and self-sender extraction are
independent, so failure in one does not discard the other. Existing bounds,
chronological presentation, source-app fallback and plaintext format remain.
No status UI, new features, permissions, services, timers or dependencies.
See VERIFICATION-3.0.29.txt and BASELINE-3.0.28-MESSAGING-RECOVERY.txt.

MML 3.0.28 (versionCode 30028) corrects incomplete MessagingStyle notification
capture in 3.0.27. The existing summary is retained, followed by the conversation
title when distinct, current messages with sender names and UTC timestamps, and
separately labeled earlier context. The newest messages in each array come first.
All text shares the existing 8192-character body budget. At most 25 messages
from each array are decoded; an excessive or malformed array is marked incomplete.
Attachment MIME types and fallback text are logged, not media bytes or private
content URIs. Incomplete or media-bearing payloads use the normal source-app
launcher fallback instead of claiming an exact original notification tap action.
No additional rows are created for earlier messages. Reposted snapshots can
repeat context. No new UI, status feature, service, timer, permission, dependency,
or storage format was introduced. Ordinary notification summary extraction is
unchanged. See VERIFICATION.txt.

MML 3.0.27 (versionCode 30027) is a bug-fix-only update to 3.0.26.
When the current process timestamp matches an earlier archive prefix, new
segments now follow the highest surviving segment number, rather than fill
an older gap. This preserves newest-first archive discovery and FIFO expiry
within the colliding prefix. No extra directory scan is required. If the
existing eight-digit range is exhausted, saving fails safely with pending
records retained; move the conflicting maximum-numbered file away and retry.
No file format, dependencies, permissions, services or timers changed.
See VERIFICATION.txt.

MML 3.0.26 (versionCode 30026) is a bug-fix-only update to 3.0.25.
Managed filenames must contain a real UTC calendar date and time and a
nonzero segment number. Impossible lookalike names are excluded from
automatic retention and archive references; they are left untouched.
The actual generated filenames, retention rules for valid names and file
format are unchanged. Use a dedicated MML folder; a valid-looking name
is still not proof of ownership or content integrity. See VERIFICATION.txt.

MML 3.0.25 (versionCode 30025) is a bug-fix-only update to 3.0.24.
Multiline notification summaries preserve leading and repeated blank lines
and stop at the existing truncation bound. Original notification tap
matching uses the corrected text. Archive parsing rejects a line that
would need truncation or Unicode normalization to construct a record;
field limits are checked after unescaping. Existing archive files are not
rewritten. No new permissions, dependencies, services, timers or format.
See VERIFICATION.txt.

MML 3.0.24 (versionCode 30024) is a bug-fix-only update to 3.0.23.
Automatic captures now normalize unsupported control characters and lone
UTF-16 surrogates at admission, matching the existing saved representation.
Valid Unicode, escaped whitespace and backslashes remain intact. Altered
notification text cannot identify an original tap action. Explicit shares
and selected text reject unsupported controls or invalid Unicode instead of
accepting text that will change during a save. No file format, permissions,
services, timers or dependency changes. See VERIFICATION.txt.

MML 3.0.23 (versionCode 30023) is a bug-fix-only update to 3.0.22.
Before appending to an existing active file, the logger now verifies the
last completed record using its byte length and a process-local SHA-256
checksum. A same-size edit to that record closes the append target and
reports a save failure without releasing the pending rows; retrying saves
those rows to a new segment. Earlier records are not scanned or authenticated.
Archive recognition rejects incomplete backslash escapes and raw control
characters, while accepting properly escaped text. No file format, permissions,
services, timers or dependency changes. See VERIFICATION.txt for limitations.

MML 3.0.22 (versionCode 30022) is a bug-fix-only update to 3.0.21.
Home archive inspection now distinguishes an actual current-process save
from a previously discovered historical file. A newly available newer
historical file can therefore be found on Home reopen. Archive inspection
requires a parseable newline-terminated UTF-8 log record within the first
64 KiB of a candidate, rather than accepting any newline. The existing
call timer comparison leaves colon-delimited numbers embedded in words or
identifiers intact. Ordinary standalone and parenthesized timer ticks
remain deduplicated. No new permissions, timers, services or file format.
See VERIFICATION.txt for reproduced failures and limitations.

MML 3.0.21 (versionCode 30021) is a bug-fix-only update to 3.0.20.
A failed finite-cap save now keeps unfinished retention retryable even if
all remaining live rows are subsequently deleted. Call deduplication now
separates literal hashes from elapsed-time tokens and resets the affected
call state after unreadable or missing notification content. Ordinary timer
updates remain deduplicated. No new permissions, format, background work,
or storage architecture. See VERIFICATION.txt and the baseline regression
results for reproduced failures and test scope.

MML 3.0.20 (versionCode 30020) is a bug-fix-only update to 3.0.19.
Existing finite-limit directory scans now recover a missing or unavailable
archive reference and recheck it if its size or document identity changed.
Home requests a reference refresh when reopened while already visible; a
failed page request preserves the refresh request for the next load. While
reading older live entries, if the current row is saved or deleted, Home
selects the next older surviving row or the archive boundary instead of
jumping to the newest event. The five-field file format, FIFO spill, memory
limits, notification capture and session rules remain unchanged.
No new permissions, dependencies, timers or background services.
See VERIFICATION.txt for test scope and device acceptance checks.

MML 3.0.19 (versionCode 30019) builds directly on 3.0.18. Home shows
an archive reference below the oldest visible event in both log views.
The existing FIFO buffer, immutable captured text, record format, retention
limits and five monochrome markers are unchanged. No new permissions.

MML 3.0.18 (versionCode 30018) builds directly on 3.0.17.
Automatic overflow now saves only the oldest rows needed to fit new rows.
Notification dismissal, listener reconnect and screen/presence events do
not intentionally reset the process session. All five record kinds now
have distinct monochrome markers. No new file format or permission.

MML 3.0.17 (versionCode 30017) builds on 3.0.16. For active call
notifications, MML logs the first post and changes in displayed text,
ignoring elapsed-time ticks. Removal resets tracking for the next call.

Version 3.0.16 was based directly on MML3 3.0.15. Android installation identity returns to
vip.thatiam.mml, with app label Modern Mobile Launcher and versionCode 30016.
The internal Java namespace stays vip.thatiam.mml3, with fully qualified
manifest component names. The RAM-first logger, five-field file format,
three byte limits, file naming and storage behavior remained unchanged in
3.0.16. The automatic spill policy is changed in 3.0.18.
Android 13 min/compile/target SDK 33. No extra dependency or permission.

UPGRADE FROM MML OR MML3

Before upgrading, save pending logs in the installed
MML via Settings > Save pending log, and back up important files. If a
separate MML3 is installed, save its pending log there as well. Back up any MML2
history you need as well. Install this build using the signing key of the
original vip.thatiam.mml installation; its version code must be higher than
that of the installed MML. This updates that application, not the separate
vip.thatiam.mml3 package. The old MML2 private files are not migrated or
read by this implementation; its old database is not intentionally removed.
The separate MML3 app's private settings and permission grants are not
transferred. Select/re-authorize the dedicated log directory, enable the
new MML notification listener and set MML as Home. If reusing a prior MML3
folder, review retention limits: existing managed files count toward them.
Disable the separate MML3 notification listener and uninstall that app only
once you verify its pending log is saved and the replacement is working.
Uninstalling it deletes its private app data. The user-selected external
log folder is not intentionally removed by the uninstall.

BUILD

JDK 17, Gradle 8.2 or compatible, Android SDK platform 33 and build-tools
34.0.0 (Android Gradle Plugin 8.2.2). Set ANDROID_HOME, or create
local.properties with sdk.dir=/path/to/android-sdk. No Gradle wrapper is
included. No third-party Android runtime dependencies.

    gradle --no-daemon :app:assembleDebug

APK: app/build/outputs/apk/debug/app-debug.apk
Install: adb install -r app/build/outputs/apk/debug/app-debug.apk

This package is source only. The Android SDK, Gradle and an emulator are
not available in the creation environment. No APK or device-test claim is
made. See VERIFICATION.txt and run sh tests/run-host-tests.sh for host tests.

FIRST USE

Hold Notifications/Full or Apps/Logs to open Settings. Choose a dedicated
local Documents or SD-card folder with Android's directory picker. Grant
notification listener access, system brightness permission if desired,
and reminder notification permission if desired. Set MML as the default
home app. Disable the obsolete separate MML3 notification listener. No
automatic migration or copying of older MML files is performed.

INTERFACE

Notifications is the detailed default view. Full is a compact overview of
notifications, application launches initiated by MML, session warnings,
shared text and DEVICE events. Both show the pending log, newest first, followed by the previous saved log
filename when available. Tap an entry for
its complete retained text and applicable Delete/Notify actions. The viewer fills the available
window area with the active gray palette, without a transparent margin or dim
background; Android system bars follow the Home screen policy. Back closes the
viewer. The existing list is retained underneath but its observer is suspended.
On dismissal, it catches up and retains the scroll anchor if still present.
Leaving the Activity closes the viewer and releases the Home list snapshot.

Full also records Screen on, Screen off, User present, Power connected and
Power disconnected, using the existing runtime system receiver. Screen and
presence records include the observed lock-screen and credential-lock state.
Screen off is not treated as proof of locking; a delayed lock may occur
between broadcasts. User present signals the system's presence event, not
continuous presence tracking. Android 13 does not give an ordinary app an
unrestricted exact keyguard transition listener. No polling or additional
permissions are used. Device events are only recorded when the MML process
is alive, Android delivers the protected broadcast, and a folder is
configured. They are not shown in Notifications. The runtime receiver uses
RECEIVER_EXPORTED for its six protected system broadcasts, permitting
privileged system senders; no ordinary app can send those protected actions.

Usage Access (PACKAGE_USAGE_STATS) was needed in MML2 for querying other
apps' historical activity. MML does not currently query that history, and
ACTION_USER_PRESENT itself does not require Usage Access. This version does
not fabricate missed unlock events or recover them after process death.
At font size 30 sp, Full renders one line per entry. Every Full row has a
48 dp minimum tap target and a uniform height at the current scaled font;
smaller fonts can show up to three lines if they fit the same target. A row
can grow only if one line plus padding needs extra space, including under
Android font scaling. Event/subject comes first, followed by timestamp and
other metadata, so User present is not hidden by the leading timestamp.
The Notifications view retains its detailed preview. Tap any row to read
its full text.

For a notification entry, tapping selectable text first invokes the original
live content action if its identity and captured text still match. If that
cannot run, MML resolves and opens the normal launcher activity of the
recorded source package, when one exists. The viewer describes this with
"Tap action: open notification; otherwise launch <app name>", or simply
"Tap action: launch <app name>" when no usable action key was captured.
A separate Open app button remains available for direct app launch. The
label is scrollable with the rest of the log. Long-press selects text; a tap
that dismisses a selection is not activation. No action is executed merely
by opening a log entry.

No notification action cache is retained. The transient bounded notification
key and post time permit a single keyed lookup on a user tap. The complete
captured title and body must also match. Truncated or unreadable text still
gets logged, but the action key is omitted. Incomplete MessagingStyle data and
media-bearing message arrays also omit the original action key. A different live notification
is not intentionally substituted. A replacement with identical complete
captured fields and identity may still be indistinguishable. The source
package is saved in the existing plaintext fields; its label and launcher
are resolved on demand. Android PendingIntents are opaque and may be
canceled or modified by their creator. An ordinary application cannot
reconstruct the original deep link or command after cancellation. If no
launcher exists and the original content action cannot run, the viewer
stays open. There is no stale-notification error dialog.
Delete in the entry viewer removes the exact selected pending notification,
launch, shared-text or device record, without a confirmation dialog, as in
3.0.15. The mandatory SESSION warning is still protected. Delete does not
cancel the source Android notification or a separately posted MML reminder,
and does not rewrite previously saved files. If the row has already been
saved, Delete reports that it is no longer live. Screen, presence and power
records (all DEVICE entries) offer Delete but no Notify/Unnotify action.
Other entries retain their existing reminder actions.

All five log kinds have different monochrome markers: SESSION filled
circle (the original bullet), NOTIFICATION open circle, LAUNCH filled
triangle, SHARED filled square, DEVICE filled diamond. The SESSION bullet
and label remain on their own line in Notifications. Full starts every row
with its marker; detailed previews and the entry viewer mark the kind.
Markers are display-only. Rows have the same left padding. Only entries
actually saved to disk leave Home on automatic overflow. Explicit Save
pending log, a successful folder switch, and shutdown still drain the
old buffer. At the end of either Home view, the previous saved log filename
identifies where the saved portion of the history continues. It is a separate
read-only reference, not an event, and appears even with no pending entries.
The full filename wraps at all font sizes. It is not a button: use the
selected log directory in a file manager or editor to read it. The file
contains all log kinds, even when Home is filtered. No entry is created,
reordered or removed merely to show the reference. If no completed saved
record is found in a managed file, no filename is shown. If inspection fails,
Home shows that the previous filename is unavailable instead of claiming no
archive exists.

The reference updates on successful writes, including overflow, explicit
save and segment rotation. Opening or resuming Home also checks the actual
selected directory on the logger worker. Empty files and incomplete first
writes without a parseable complete record are skipped. At most the first
64 KiB of each candidate is inspected. A file containing completed
records plus an incomplete final line can still be referenced. On restart,
the newest retained managed filename identifies the previous archive, using
the existing timestamp/segment ordering (subject to clock corrections).
Within the current process the most recent successfully saved file is
preferred if still present. Folder switches never reference the old folder's
archives from the new folder. External moves/deletions and changes to the reference file size or document
identity are checked on reopen or resume, and during existing directory
scans. A successful scan can also recover an unavailable reference. Same-size
external edits are not detected by metadata-only reconciliation; Home reopen
checks for a parseable complete record in the first 64 KiB, not full file
integrity. No periodic watch is added.
Native ListView recycles rows. There are no Latest/Older controls, archive
browser, persistent archive index, database, or history tail reader.

The reverse-colored bottom button toggles Apps/Logs. Apps uses equal-height
two-line text bricks. Hold either navigation button for Settings. Font size
12-30 sp, bold text, #101010/#B0B0B0 color inversion, thin button borders,
and settings scroll anchoring are retained from 3.0.5. Horizontal swipes over
the log adjust system brightness: 70 percent of screen width spans brightness
1 to 255. Release commits manual brightness; cancel does not. Both MML's
main window and its full-size log viewer use opaque black status and
navigation bars with the system's light icons, independent of inversion.
The theme supplies matching initial colors, and the native insets controller
restores visible bars on resume/focus if needed. There are no repeated
legacy system-UI flag writes during content rebuilds. Returning Home does
not rebuild an already suitable Notifications screen. Actual OEM navigation
animation and contrast need physical-device confirmation. Android's own
permission screens and notifications use the system theme.

Tap Notify on a log entry to keep its title and text in the Android
notification area. Selection takes effect when the private copy is saved.
Each chosen row has its own reminder. Reminders have no expiration date.
Saving or deleting the original log, changing log folders, or reaching a log
size limit leaves the reminder available. Opening MML, a completed reboot
after unlock, or an in-place app update restores missing cards. After a
force-stop, open MML to restore them. Android notification permission and
the Log reminders channel must be enabled for the cards to appear.

Use Unnotify on the live entry or Delete on the card to remove that reminder.
Settings > Clear reminders removes every MML3 log reminder. These actions
also take effect for future sessions and leave the underlying logs alone.
An ordinary system dismissal can be reversed on the next restore. The
private copy is kept in app data and is lost if app data is cleared.

On update from 3.0.29, MML imports any of its reminder cards Android still
shows at first restore. A missing old card has no saved Notify choice to
import. If you find the appointment text in a saved log, share that text
to MML, then open the new entry and tap Notify.

Send to MML and Log in MML accept standard Android text/plain shares and
selected text (in compatible apps). A confirmation now means admission to
the pending memory buffer, NOT disk persistence. Text over 8192 UTF-16 code
units is rejected rather than silently shortened for shares. Shares with unsupported
control characters or malformed UTF-16 are rejected instead of silently altered. Notification
record titles and bodies retain the previous bounded capture policy. Settings
-> Save pending log explicitly writes the batch before a backup or upgrade.

THREE LIMITS

    Setting                       Default       Allowed values
    Home log memory (KiB)          256           64-4096
    Individual log file (KiB)     1024           64-65536 or 0
    Total managed log size (MiB)   32            1-4096 or 0

0 means unlimited for disk settings only. An unlimited live RAM budget would
defeat the resource goal. The memory limit charges each pending record 512
bytes plus twice the number of UTF-16 code units in its fields (including a
notification key of at most 4096 code units, held only in RAM). This is a
conservative accounting estimate for text, objects and references, not an
exact measurement of the Java heap. It is not a cap on the entire process.
The separate serial input queue has at most 512 ordinary commands and a
1 MiB estimated charge for queued records. One additional queue slot is
reserved for a Home page request and one for a shutdown save. UI lists refer to the same record
objects; transient formatting, snapshots, dialogs, native widgets, thread
and other Android allocations are additional. Actual ART memory use requires
measurement on the target device.

1. Add a record to RAM. Ordinary admission below the memory limit performs
   no log-file reads, writes, directory scans or opens.
2. If adding a record would exceed the memory limit, save only the minimum
   oldest prefix required to fit the incoming record. Release each completed
   record and stop when there is enough room. Newer entries remain live.
   No count-based Home limit, and no log I/O for ordinary inputs below the
   limit. At sustained capacity this exact FIFO policy can write on each
   overflowing input, instead of amortizing over a complete buffer drain.
   This trades more provider operations for longer live-log retention.
3. Append to the current session file, opening it once per group of records
   that fits. If the next complete line would exceed the file limit, start a
   new file. The effective file cap is the smaller finite disk limit, so a
   single active file cannot exceed a finite total cap during normal writes.
4. After saving a group, expire oldest closed managed files until the total
   (including the active file) is within the selected limit. Finite total
   retention enumerates the directory once per nonempty save. Unlimited
   total retention checks the current document only, enumerating the folder
   when a new segment is needed or an individual lookup is unexpectedly empty,
so that a missing result does not abandon an existing candidate. Applying
   limits explicitly can also list and expire files. If deletion fails,
   further saves stop while the folder remains over budget; free RAM may
   still accept records. Save pending log retries outstanding expiry even
   if the pending buffer is empty, including when an earlier finite-limit
   application or finite-cap save failed before it could enumerate the folder. There can be a temporary excess after
   failed cleanup or external changes. A full device may require the user
   to free space before a save can succeed.
5. A shutdown broadcast requests a final save of admitted entries. The
   shutdown command has a reserved queue slot and finishes the asynchronous
   receiver after the serial worker has attempted the write. Shutdown is
   best effort; Android may stop the process or time out the broadcast.

Folder changes flush pending records to their original directory under the
old limits before switching. If saving fails, pending records remain in the
original buffer; new events may be rejected until the old folder is accessible.
Settings may already show the newly requested folder. An explicit failed
apply or save reports the error; restore access or reselect the original
folder as needed.
Changing the memory limit to less than the current charge saves just enough
of the oldest entries to fit the new limit.
Disk retention limits take effect on an explicit settings application or save.
If the worker queue rejects a settings application, the explicit operation
reports the rejection. Save pending log reconciles the selected folder and limits even
with an empty Home log; the shutdown save also reconciles that configuration.
A save or shutdown captures the current preferences at submission. Earlier
pending records are saved to their original folder under its original limits
before a changed folder is adopted. A failed switch leaves the new folder
untouched until the original pending save completes. An invalid new folder
is reported after attempting to save the earlier batch. Repeated unchanged
empty saves do not enumerate the directory.

FILE FORMAT AND SESSION POLICY

    MML3-session-2026-11-25_21-31-02.123Z-00000001.log.txt
    MML3-session-2026-11-25_21-31-02.123Z-00000002.log.txt

The filename timestamp is the UTC start of the logger's process session.
The numeric suffix increases within that session when files fill or the
active file is moved/changed. A new process never adopts a prior session's
file. One session-start warning is admitted at the beginning of the first
configured session, before ordinary entries. If its initial queued admission
fails, a subsequent successful admission must first admit the SESSION marker.
No duplicate is added after admission has succeeded:

    Session started.
    Not vegetarian?  www.bloodguiltcurse.net will change your mind.

The saved format is unchanged from 3.0.5: one UTF-8 line with five tab-separated
fields: ISO offset timestamp, kind, package, title, body. DEVICE is an
additional kind; existing records and the five-field format remain compatible.
Embedded tabs,
newlines, carriage returns and backslashes are escaped as \\t, \\n, \\r and
\\\\ respectively (one backslash escape in the actual file). Other control
characters are replaced with spaces in automatic captures at admission; lone
UTF-16 surrogates become question marks. Explicit shares reject these inputs.
Read or archive files with any text
editor. No binary state, duplicate copy, compression, or hidden checkpoint. Captured
records are immutable snapshots; dismissal or replacement of an Android
notification does not edit or delete its earlier captured log record.

Only names in the existing exact MML3-session-* filename format are eligible for
automatic expiry. Earlier MML files and unrelated files are neither counted
nor deleted. Move backups outside the managed directory. Expiry prefers archives outside the current session before
expiring current-session segments. Within each group, the session timestamp
and segment sequence in the name determine order. This prevents a backward
clock correction from causing new segments to expire before prior sessions
merely because their timestamps sort earlier. Ordering among previous
sessions may still be affected by past clock corrections; same-millisecond
session-name collisions cannot be distinguished by filename. Avoid concurrent modification of an
active file during a save. A file moved or changed between saves is not adopted
as a new append target; MML creates a new segment instead. Same-size external
edits cannot always be detected. Concurrent file editing is not supported.

FAILURE AND DURABILITY

Completed records are removed from RAM after successful write calls. A
failed or partial line leaves the corresponding record pending. A retry may
reuse an unchanged append target only after verifying its expected name,
URI, size and complete last line (or zero length). This avoids accumulating
empty files after repeated no-progress writes or verification failures. A
changed file or incomplete tail is not appended to. Such a file can retain
an incomplete final fragment; a subsequent save uses a fresh segment.
Previously created empty files are not automatically removed merely because
of their size. A failed save delays another input-triggered save attempt
for five seconds of monotonic elapsed time. There is no scheduled retry or
wake-up; the next qualifying input may retry. Free RAM still accepts records.
Overflow events that cannot be admitted are rejected, including during the
delay even if storage has just recovered. Explicit Save pending log and
shutdown bypass the delay. No automatic retry loop or second storage system. Close or
power failures can make durability ambiguous. There is no per-record fsync.

Unexpected process termination, force-stop, power loss or an undelivered
shutdown notice may lose the pending rows and queued events. Android can
terminate and recreate the MML process while the phone is locked. A new
SESSION marker/time means that the process session has restarted; a mere
Activity recreation or notification listener reconnection in the same
process does not start a new session. Neither the 3.0.18 FIFO change nor the 3.0.19 archive reference adds
a persistent checkpoint or restores unsaved rows after process death. Previously
saved data is not read back into Home. This is a deliberate trade-off of the
agreed write-on-memory-limit design. Save pending log before an update or
backup if you want the unsaved batch. An overloaded queue, full RAM buffer
with unavailable storage, or disconnected Android listener can miss events.
The Debugging info screen and persistent log-warning preference updates
are discontinued. Explicit user actions still report failures; automatic
failures are recorded in Android logcat, with consecutive identical errors
suppressed within the process. There is no persistent in-app diagnostic
history. No guarantee of notification capture exists while Android has
disabled or disconnected the listener.

RESOURCE POLICY

The log worker and the separate reminder worker each expire after 15 seconds
idle. The existing runtime receiver
handles shutdown and the added screen/presence/power broadcasts. The Android
system-bound notification listener handles capture. The reminder receiver handles
Delete, completed boot and package replacement. Only reminders use the
private snapshot file. Reminder restoration reads MML-owned active cards. Device records share
the same memory budget and may cause oldest entries to be saved sooner. There are
no additional registration loops or background state polls.
No timer, polling, wake lock, scheduled job, foreground service, custom
rendering framework, database, network permission, or startup capture of
other apps' existing notifications. UI invalidations are coalesced and only posted when
Home has an observer and the pending buffer changed. Identical filtered
snapshots do not trigger an adapter rebind. Compact row formatting copies at
most 241 summary code units before truncation, rather than copying the full
message. Ordinary UI updates take a bounded memory snapshot, not a file read. Opening
or resuming Home requests an archive reference refresh on the worker: one
directory listing and bounded line-termination checks on candidate files. While the full-size
viewer is open, the snapshot can retain old records even after a flush; this
trades bounded additional retention for preserving the existing list. The
opaque dialog is still an additional window, so no net memory reduction is
claimed. No list-refresh callbacks are requested while the viewer is open.
There is
no periodic refresh. Each Activity keeps at most one in-flight page request;
changing screens invalidates its result without starting more requests until
completion. The visible log then catches up once if necessary. Native row
recycling limits display allocations.
The launcher logs its own app launches, not other apps' usage history.

Log text may contain private messages or other sensitive data. Files are
intentionally user-accessible. Keep the selected directory appropriately
protected. For reference, application source consists of ten Java files.

Battery efficiency and actual memory consumption are design goals, not yet
measured Android results. Compare 3.0.17 and 3.0.18 with the same notification
workload, brightness, permissions, and idle duration on a physical phone.
