#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT HUP INT TERM
src=app/src/main/java/vip/thatiam/mml3
javac --release 8 -d "$work" $(find tests/doubles -name '*.java' -print) \
    "$src/LogRecord.java" "$src/Retention.java" "$src/LogStore.java" "$src/Logger.java" \
    "$src/ReminderStore.java" "$src/Reminders.java" "$src/ShareActivity.java" "$src/ReminderReceiver.java" "$src/NotificationCapture.java" \
    tests/StorageTest.java tests/LoggerTest.java tests/QueueTest.java tests/DisplayTest.java tests/ReminderTest.java tests/ReminderPersistenceTest.java tests/ResourceStressTest.java tests/NotificationActionTest.java tests/LongRunTest.java tests/ConfigurationRecoveryTest.java tests/ClockRetentionTest.java tests/TruncatedActionTest.java tests/DeviceEventTest.java tests/SessionRetentionTest.java tests/ArchiveReferenceTest.java tests/ArchiveRegressionTest.java tests/ViewportTest.java tests/RecoveryRegressionTest.java tests/IntegrityRegressionTest.java tests/TailIntegrityTest.java tests/TextRoundTripTest.java tests/MultilineRegressionTest.java tests/ManagedFilenameTest.java tests/SegmentOrderingTest.java tests/MessagingCaptureTest.java tests/MessagingRecoveryTest.java
for case in StorageTest LoggerTest QueueTest DisplayTest ReminderTest ResourceStressTest NotificationActionTest LongRunTest ConfigurationRecoveryTest ClockRetentionTest TruncatedActionTest DeviceEventTest SessionRetentionTest ArchiveReferenceTest ArchiveRegressionTest ViewportTest RecoveryRegressionTest IntegrityRegressionTest TailIntegrityTest TextRoundTripTest MultilineRegressionTest ManagedFilenameTest SegmentOrderingTest MessagingCaptureTest MessagingRecoveryTest; do
    java -Xmx64m -cp "$work" "vip.thatiam.mml3.$case"
done
mkdir "$work/private-files"
for stage in november december remove reopen; do
    java -Xmx64m -cp "$work" vip.thatiam.mml3.ReminderPersistenceTest "$stage" "$work/private-files"
done
javac -d "$work" tests/ParseSources.java
java -cp "$work" ParseSources app/src/main/java
python3 - <<'PY'
from pathlib import Path
import xml.etree.ElementTree as ET
files = list(Path('app/src/main').rglob('*.xml'))
for f in files:
    ET.parse(f)
print('PASS: XML well-formedness of %d files.' % len(files))
ns = '{http://schemas.android.com/apk/res/android}'
app = ET.parse('app/src/main/AndroidManifest.xml').getroot().find('application')
assert app.get(ns + 'label') == 'Modern Mobile Launcher'
assert "applicationId 'vip.thatiam.mml'" in Path('app/build.gradle').read_text()
assert "namespace 'vip.thatiam.mml3'" in Path('app/build.gradle').read_text()
assert "versionCode 30030" in Path('app/build.gradle').read_text()
assert all(e.get(ns+'name').startswith('vip.thatiam.mml3.') for e in app if e.tag in ('activity','activity-alias','receiver','service'))
for tag, name, label, action in [('activity', 'vip.thatiam.mml3.ShareActivity', 'Log in MML', 'PROCESS_TEXT'), ('activity-alias', 'vip.thatiam.mml3.SendToMML', 'Send to MML', 'SEND')]:
    component = next(e for e in app.findall(tag) if e.get(ns + 'name') == name)
    assert component.get(ns + 'exported') == 'true' and component.get(ns + 'label') == label
    intent = component.find('intent-filter')
    assert intent.find('action').get(ns + 'name') == 'android.intent.action.' + action
    assert intent.find('category').get(ns + 'name') == 'android.intent.category.DEFAULT'
    assert intent.find('data').get(ns + 'mimeType') == 'text/plain'
    if tag == 'activity-alias': assert component.get(ns + 'targetActivity') == 'vip.thatiam.mml3.ShareActivity'
print('PASS: native share and selected-text intent-filter declarations.')
receiver = next(e for e in app.findall('receiver') if e.get(ns + 'name') == 'vip.thatiam.mml3.ReminderReceiver')
assert receiver.get(ns + 'exported') == 'false' and {e.get(ns+'name') for e in receiver.findall('intent-filter/action')} == {
    'android.intent.action.BOOT_COMPLETED', 'android.intent.action.MY_PACKAGE_REPLACED'}
manifest = ET.parse('app/src/main/AndroidManifest.xml').getroot()
assert any(e.get(ns+'name') == 'android.permission.RECEIVE_BOOT_COMPLETED' for e in manifest.findall('uses-permission'))
main = Path('app/src/main/java/vip/thatiam/mml3/MainActivity.java').read_text()
footer = main.split('private void footer()', 1)[1].split('private void showLog()', 1)[0]
assert 'log ? "Apps" : "Logs"' in footer and 'log ? this::showApps : this::showLog, true' in footer
assert 'settingsLongPress(next)' in footer and 'settingsLongPress(viewToggle)' in main
assert 'button("Settings", this::showSettings)' not in main
assert 'button("Back", this::closeSettings)' in footer
assert 'setOnLongClickListener(v -> { openSettings(); return true; })' in main
assert 'rememberSettingsPosition(settingsSizes)' in main and 'restoreSettingsPosition(scroll, settings)' in main
assert 'getChildAt(index).getTop() - offset' in main
assert 'Debugging' not in main and 'readError' not in main
settings = main.split('private void renderSettings()',1)[1].split('private EditText limitField',1)[0]
assert 'Clear log warning' not in settings and 'Log directory:' not in settings
assert '0 = Unlimited' in main and 'Home log memory (64-4096 KiB)' in main and 'Total log size (1-4096 MiB)' in main
assert 'Save pending log' in main and 'logger.page(filter' in main
assert 'active_entries' not in main and 'archive_files' not in main
assert '#B0B0B0' in main and '#D0D0D0' not in main
assert 'notificationsOnly = !notificationsOnly;' in main and 'notificationsOnly ? "Notifications" : "Full"' in main
assert 'setMaxLines(LogRecord.fullRowLines(font, height, 2 * padding, line))' in main and 't.setMinHeight(dp(48))' in main
assert 'int height = Math.max(dp(48), line + 2 * padding)' in main
assert 'new android.widget.AbsListView.LayoutParams(-1, height)' in main
assert 't.setMaxLines(7)' in main and 'setIncludeFontPadding(false)' in main
reminders = Path('app/src/main/java/vip/thatiam/mml3/Reminders.java').read_text()
assert 'ReminderReceiver.deleteAction(context, tag)' in reminders and '"Delete", delete' in reminders
assert 'Reminders::restore' in main.split('protected void onResume()', 1)[1].split('protected void onPause()', 1)[0]
assert 'Reminders::clear' in main
assert 'button("Latest"' not in main and 'button("Older"' not in main
assert 'root.addView(title)' not in main and 'root.addView(status)' not in main
assert 't.setLines(2)' in main and '2 * t.getLineHeight()' in main
assert 'button("Log limits"' in main and 'button("Clear log warning"' not in main
viewer = main.split('private void detail(LogStore.Row row)',1)[1].split('private int dialogTheme()',1)[0]
assert 'new Dialog(this, R.style.LogViewerTheme)' in viewer and 'new AlertDialog' not in viewer
assert 'window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)' in viewer
assert 'window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(bg))' in viewer
assert 'window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)' in viewer
assert 'setCanceledOnTouchOutside(false)' in viewer
assert 'logger.clearObserver(this)' in viewer and 'generation++; refreshPending = false;' in viewer
assert 'dialog.setOnDismissListener' in viewer and 'logger.setObserver(this)' in viewer and 'load();' in viewer
assert 'detailDialog != null' in main.split('private void load()',1)[1].split('@Override public void changed()',1)[0]
assert 'setTextIsSelectable(true)' in viewer and 'message.hasSelection()' in viewer and 'NotificationCapture.openOrLaunch(r' in viewer
assert 'if (r.canDelete())' in viewer and 'if (r.canNotify())' in viewer
assert 'if (!row.record.canNotify())' in reminders
assert 'button("Delete"' in viewer and 'logger.deleteEntry(row' in viewer and 'button("Close"' not in viewer
assert 'closeDetail();' in main.split('protected void onPause()',1)[1].split('protected void onNewIntent',1)[0]
styles = ET.parse('app/src/main/res/values/styles.xml').getroot()
viewer_style = next(e for e in styles.findall('style') if e.get('name') == 'LogViewerTheme')
values = {e.get('name'):e.text for e in viewer_style.findall('item')}
assert values['android:windowIsFloating']=='false' and values['android:windowIsTranslucent']=='false'
assert values['android:backgroundDimEnabled']=='false' and values['android:windowNoTitle']=='true'
load = main.split('private void load()',1)[1].split('@Override public void changed()',1)[0]
assert 'if (loading) { refreshPending = true; return; }' in load
assert load.index('loading = false;') < load.index('if (token != generation')
assert 'loading = refreshPending = false;' not in main
assert 'wantReminder ? pins.pin(row) : pins.remove(row.tag())' in viewer and '!dialog.isShowing()' in viewer
print('PASS: opaque full-size viewer, observer suspension, Back dismissal, one in-flight page and explicit reminder action static wiring (not Android UI execution).')
logger = Path('app/src/main/java/vip/thatiam/mml3/Logger.java').read_text()
assert 'events, Context.RECEIVER_EXPORTED' in logger and 'Intent.ACTION_USER_PRESENT' in logger
assert 'PACKAGE_USAGE_STATS' not in Path('app/src/main/AndroidManifest.xml').read_text()
assert 'log_error' not in logger and 'clearError' not in logger
assert 'window.setStatusBarColor(Color.BLACK)' in main and 'window.setNavigationBarColor(Color.BLACK)' in main
assert 'setSystemUiVisibility' not in main
assert 'WindowInsets.Type.systemBars()' in main and 'onWindowFocusChanged' in main
assert 'systemBars(window);' in viewer and 'Tap action: ' in viewer
assert 'Original notification action is no longer available' not in main
assert 'launchIntent(pkg)' in main and 'getLaunchIntentForPackage(pkg)' in main
base_style = next(e for e in styles.findall('style') if e.get('name') == 'AppTheme')
base_values = {e.get('name'):e.text for e in base_style.findall('item')}
assert base_values['android:statusBarColor'] == '#000000' and base_values['android:navigationBarColor'] == '#000000'
assert base_values['android:windowLightStatusBar'] == 'false' and base_values['android:windowLightNavigationBar'] == 'false'
assert 'rows.size() + (archiveFooter.isEmpty() ? 0 : 1)' in main
assert 'if (p == rows.size())' in main and 't.setMaxLines(Integer.MAX_VALUE)' in main
assert 'public boolean isEnabled(int p) { return p < rows.size(); }' in main
assert 'rows.equals(page.rows) && archiveFooter.equals(page.archiveFooter)' in main
assert 'logger.page(filter, refresh,' in main and 'refreshArchive = true;' in main
assert 'position >= 0 && position < rows.size()' in main
print('PASS: archive filename footer after live entries, untruncated display, non-record click guard and metadata-only update wiring (not UI execution).')
assert 'refreshArchive = true; load();' in main.split('protected void onNewIntent',1)[1].split('public void onBackPressed',1)[0]
assert 'refreshArchive |= refresh;' in load and 'top < logList.getPaddingTop()' in load
assert 'setSelectionFromTop(page.positionFor(anchor), 0)' in load
print('PASS: Home archive refresh retry and viewport fallback static wiring (not UI execution).')
assert 'returnToLog = false;'  in main.split('protected void onNewIntent',1)[1].split('public void onBackPressed',1)[0]
print('PASS: debug UI removal, shared high-contrast bars policy, Home return and tap-action static wiring (not UI execution).')
print('PASS: non-exported reminder receiver declaration and static UI/action wiring checks (not UI execution).')
PY
