package vip.thatiam.mml3;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.app.role.RoleManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.GridView;
import android.widget.EditText;
import android.text.InputType;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Comparator;

/** Standard Android views. No animations, periodic UI work or custom rendering engine. */
public final class MainActivity extends Activity implements Logger.Observer {
    private static final int PICK_FOLDER = 10, REMINDER_PERMISSION = 11, HOME_ROLE = 12;
    private Logger logger;
    private LinearLayout root;
    private ListView logList;
    private LogAdapter logAdapter;
    private Dialog detailDialog;
    private final ArrayList<LogStore.Row> rows = new ArrayList<>();
    private boolean notificationsOnly = true, visible, loading, refreshPending, refreshArchive;
    private String archiveFooter = "";
    private String screen = "Log";
    private int generation, bg, fg;
    private float font;
    private String settingsReturn = "Log";
    private ScrollView settingsScroll;
    private LinearLayout settingsContent, settingsSizes;
    private int settingsAnchor, settingsOffset;
    private boolean restoringSettings;
    private float downX, downY;
    private int startingBrightness;
    private boolean tracking, swiping, canceledSwipe, returnToLog;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        logger = Logger.get(this);
        logger.startSession();
        if (state != null) notificationsOnly = state.getBoolean("notifications", true);
        showLog();
        systemBars(getWindow());
    }
    @Override protected void onSaveInstanceState(Bundle state) {
        state.putBoolean("notifications", notificationsOnly);
        super.onSaveInstanceState(state);
    }
    @Override protected void onResume() {
        super.onResume();
        Reminders.submit(this, Reminders::restore, null);
        visible = true;
        systemBars(getWindow());
        if (returnToLog) { returnToLog = false; showLog(); }
        else if ("Log".equals(screen)) {
            if (detailDialog == null) { refreshArchive = true; logger.setObserver(this); load(); }
        }
        else if ("Settings".equals(screen)) showSettings();
        else if ("Apps".equals(screen)) showApps();
    }
    @Override protected void onPause() {
        visible = false;
        closeDetail();
        logger.clearObserver(this);
        generation++;
        refreshPending = false; // an outstanding page keeps its slot until completion
        rows.clear(); archiveFooter = "";
        if (logAdapter != null) logAdapter.notifyDataSetChanged();
        if (swiping) resetBrightnessPreview();
        tracking = swiping = canceledSwipe = false;
        super.onPause();
    }
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent.hasCategory(Intent.CATEGORY_HOME)) {
            boolean rebuild = returnToLog || !notificationsOnly || !"Log".equals(screen) || detailDialog != null;
            returnToLog = false;
            notificationsOnly = true;
            if (rebuild) showLog();
            else if (visible) { refreshArchive = true; load(); }
        }
    }
    @Override public void onBackPressed() {
        if ("Settings".equals(screen)) { closeSettings(); return; }
        if (!"Log".equals(screen) || !notificationsOnly) {
            notificationsOnly = true; showLog();
        } else {
            // The default launcher remains on its home screen.
        }
    }
    private int dp(float value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private void palette() {
        boolean inverse = logger.prefs.getBoolean("inverse", false);
        bg = Color.parseColor(inverse ? "#B0B0B0" : "#101010");
        fg = Color.parseColor(inverse ? "#101010" : "#B0B0B0");
        font = Math.max(12, Math.min(30, logger.prefs.getFloat("font", 16)));
    }
    // Stable high-contrast Android chrome, independent of the content palette.
    // Do not write legacy UI visibility flags on every screen rebuild or copy
    // them from another window. Android 13 already has an insets controller.
    private static void systemBars(Window window) {
        if (window == null) return;
        if (window.getStatusBarColor() != Color.BLACK) window.setStatusBarColor(Color.BLACK);
        if (window.getNavigationBarColor() != Color.BLACK) window.setNavigationBarColor(Color.BLACK);
        if ((window.getAttributes().flags & WindowManager.LayoutParams.FLAG_FULLSCREEN) != 0)
            window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        WindowInsetsController controller = window.getInsetsController();
        if (controller == null) return;
        int light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
        if ((controller.getSystemBarsAppearance() & light) != 0)
            controller.setSystemBarsAppearance(0, light);
        if (controller.getSystemBarsBehavior() != WindowInsetsController.BEHAVIOR_DEFAULT)
            controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_DEFAULT);
        WindowInsets insets = window.getDecorView().getRootWindowInsets();
        if (insets == null || !insets.isVisible(WindowInsets.Type.systemBars()))
            controller.show(WindowInsets.Type.systemBars());
    }
    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) systemBars(getWindow());
    }
    private TextView text(String value, float sp) {
        TextView t = new TextView(this);
        t.setText(value); t.setTextColor(fg); t.setTextSize(sp);
        t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        t.setPadding(dp(8), dp(5), dp(8), dp(5));
        return t;
    }
    // Native drawables: a flat outline and instantaneous pressed-state inversion.
    private GradientDrawable outline(int fill, int stroke) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill); shape.setStroke(dp(1), stroke);
        return shape;
    }
    private StateListDrawable controlBackground(boolean reverse) {
        int fill = reverse ? fg : bg, ink = reverse ? bg : fg;
        StateListDrawable states = new StateListDrawable();
        int muted = Color.rgb((Color.red(bg) + Color.red(fg)) / 2,
                (Color.green(bg) + Color.green(fg)) / 2,
                (Color.blue(bg) + Color.blue(fg)) / 2);
        states.addState(new int[]{-android.R.attr.state_enabled}, outline(fill, muted));
        states.addState(new int[]{android.R.attr.state_pressed}, outline(ink, fill));
        states.addState(new int[]{}, outline(fill, ink));
        return states;
    }
    private ColorStateList controlText(boolean reverse) {
        int fill = reverse ? fg : bg, ink = reverse ? bg : fg;
        return new ColorStateList(new int[][]{
                {-android.R.attr.state_enabled}, {android.R.attr.state_pressed}, {}},
                new int[]{Color.rgb((Color.red(bg) + Color.red(fg)) / 2,
                        (Color.green(bg) + Color.green(fg)) / 2,
                        (Color.blue(bg) + Color.blue(fg)) / 2), fill, ink});
    }
    private Button button(String label, Runnable action) { return button(label, action, false); }
    private Button button(String label, Runnable action, boolean reverse) {
        Button b = new Button(this);
        b.setAllCaps(false); b.setText(label); b.setTextSize(font);
        b.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        b.setTextColor(controlText(reverse));
        b.setBackgroundTintList(null);
        b.setBackground(controlBackground(reverse));
        b.setStateListAnimator(null);
        b.setMinimumHeight(dp(48)); b.setMinHeight(dp(48));
        b.setPadding(dp(8), dp(8), dp(8), dp(8));
        b.setOnClickListener(v -> action.run());
        return b;
    }
    private void base(String name) {
        closeDetail();
        screen = name;
        if (!"Settings".equals(name)) {
            settingsScroll = null; settingsContent = null; settingsSizes = null; restoringSettings = false;
        }
        generation++; refreshPending = false;
        if (!"Log".equals(name)) {
            logger.clearObserver(this);
            rows.clear(); archiveFooter = ""; logList = null; logAdapter = null;
        } else if (visible) logger.setObserver(this);
        palette();
        root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(bg);
        root.setPadding(dp(4), dp(4), dp(4), dp(4));
        setContentView(root);
    }
    private LinearLayout bar() { LinearLayout b = new LinearLayout(this); b.setOrientation(LinearLayout.HORIZONTAL); return b; }
    private void weight(LinearLayout bar, Button button) {
        bar.addView(button, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    }
    private void settingsLongPress(Button control) {
        control.setOnLongClickListener(v -> { openSettings(); return true; });
    }
    private void footer() {
        if ("Settings".equals(screen)) { root.addView(button("Back", this::closeSettings)); return; }
        boolean log = "Log".equals(screen);
        Button next = button(log ? "Apps" : "Logs", log ? this::showApps : this::showLog, true);
        next.setContentDescription((log ? "Apps" : "Logs") + ". Hold for Settings.");
        settingsLongPress(next);
        root.addView(next);
    }
    private void openSettings() {
        settingsReturn = screen;
        settingsAnchor = 0; settingsOffset = 0;
        showSettings();
    }
    private void closeSettings() {
        if ("Apps".equals(settingsReturn)) showApps(); else showLog();
    }
    private void showLog() {
        base("Log");
        Button viewToggle = button(notificationsOnly ? "Notifications" : "Full", () -> {
            notificationsOnly = !notificationsOnly;
            showLog();
        }, true);
        settingsLongPress(viewToggle);
        viewToggle.setContentDescription(notificationsOnly
                ? "Notifications view. Switch to Full. Hold for Settings." : "Full view. Switch to Notifications. Hold for Settings.");
        root.addView(viewToggle);
        logList = new ListView(this);
        logList.setDivider(new android.graphics.drawable.ColorDrawable(fg));
        logList.setDividerHeight(dp(1));
        logList.setCacheColorHint(bg);
        logAdapter = new LogAdapter();
        rows.clear(); archiveFooter = ""; refreshArchive = true;
        logList.setAdapter(logAdapter);
        logList.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < rows.size()) detail(rows.get(position));
        });
        root.addView(logList, new LinearLayout.LayoutParams(-1, 0, 1f));
        footer();
        if (visible) load();
    }
    private void load() {
        if (!visible || !"Log".equals(screen) || detailDialog != null) return;
        if (loading) { refreshPending = true; return; }
        final int token = ++generation;
        final boolean filter = notificationsOnly;
        loading = true; refreshPending = false;
        final boolean refresh = refreshArchive;
        refreshArchive = false;
        logger.page(filter, refresh, (page, error) -> {
            loading = false;
            if (token != generation || !visible || !"Log".equals(screen) || detailDialog != null) {
                // A screen change invalidates the result, not the outstanding
                // request. Let the current visible screen catch up once.
                if (refreshPending) load();
                return;
            }
            if (error != null) {
                // A rejected or failed page must not consume a requested archive
                // refresh. Retry on the next ordinary load, not on a timer.
                refreshArchive |= refresh;
                if (refreshPending) load();
                return;
            }
            // A hidden launch or a coalesced callback can leave the view identical.
            if (rows.equals(page.rows) && archiveFooter.equals(page.archiveFooter)) { if (refreshPending) load(); return; }
            int first = logList.getFirstVisiblePosition();
            View child = logList.getChildAt(0);
            int top = child == null ? 0 : child.getTop();
            boolean reading = child != null && (first > 0 || top < logList.getPaddingTop());
            LogStore.Row anchor = reading && first < rows.size() ? rows.get(first) : null;
            boolean atArchive = reading && first == rows.size() && !archiveFooter.isEmpty();
            rows.clear(); rows.addAll(page.rows); archiveFooter = page.archiveFooter;
            logAdapter.notifyDataSetChanged();
            int position = anchor == null ? -1 : rows.indexOf(anchor);
            if (position >= 0) logList.setSelectionFromTop(position, top);
            else if (atArchive && !archiveFooter.isEmpty()) logList.setSelectionFromTop(rows.size(), top);
            else if (anchor != null) logList.setSelectionFromTop(page.positionFor(anchor), 0);
            else if (atArchive && !rows.isEmpty()) logList.setSelection(rows.size() - 1);
            else logList.setSelection(0);
            if (refreshPending) load();
        });
    }
    @Override public void changed() { load(); }
    private final class LogAdapter extends BaseAdapter {
        public int getCount() { return rows.size() + (archiveFooter.isEmpty() ? 0 : 1); }
        public Object getItem(int p) { return p < rows.size() ? rows.get(p) : archiveFooter; }
        public boolean areAllItemsEnabled() { return false; }
        public boolean isEnabled(int p) { return p < rows.size(); }
        public int getViewTypeCount() { return 2; }
        public int getItemViewType(int p) { return p < rows.size() ? 0 : 1; }
        public long getItemId(int p) { return p; }
        public View getView(int p, View convert, ViewGroup parent) {
            TextView t = convert instanceof TextView ? (TextView) convert : text("", font);
            // The non-interactive archive reference comes AFTER the oldest
            // visible row. It is not a record and never offers Delete/Notify.
            if (p == rows.size()) {
                t.setText(archiveFooter);
                t.setGravity(Gravity.CENTER_VERTICAL);
                t.setPadding(dp(8), dp(5), dp(8), dp(5));
                t.setIncludeFontPadding(true);
                t.setEllipsize(null);
                t.setMaxLines(Integer.MAX_VALUE);
                t.setLayoutParams(new android.widget.AbsListView.LayoutParams(-1, -2));
                return t;
            }
            LogRecord r = rows.get(p).record;
            // Reset every recycled row; all log types have the same left padding.
            t.setGravity(Gravity.CENTER_VERTICAL);
            t.setText(r.displayRow(notificationsOnly));
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            if (notificationsOnly) {
                t.setIncludeFontPadding(true);
                t.setPadding(dp(8), dp(5), dp(8), dp(5));
                t.setMinHeight(dp(48));
                t.setMaxLines(7);
                t.setLayoutParams(new android.widget.AbsListView.LayoutParams(-1, -2));
            } else {
                // A uniform tap target at each font size. Only enlarge it
                // if one line needs more room (e.g. Android font scaling).
                t.setIncludeFontPadding(false);
                int padding = dp(4);
                t.setPadding(dp(8), padding, dp(8), padding);
                int line = Math.max(1, t.getLineHeight());
                int height = Math.max(dp(48), line + 2 * padding);
                t.setMinHeight(dp(48));
                t.setMaxLines(LogRecord.fullRowLines(font, height, 2 * padding, line));
                t.setLayoutParams(new android.widget.AbsListView.LayoutParams(-1, height));
            }
            return t;
        }
    }
    // Close without restarting the observer when the Activity is leaving Log.
    private void closeDetail() {
        Dialog old = detailDialog;
        detailDialog = null;
        if (old != null) old.dismiss();
    }
    private void detail(LogStore.Row row) {
        if (detailDialog != null || !visible || !"Log".equals(screen)) return;
        LogRecord r = row.record;
        boolean notification = LogRecord.NOTIFICATION.equals(r.kind);
        // A native, opaque, non-floating Dialog. It occupies the available
        // window area, without changing the system-bar/fullscreen policy.
        Dialog dialog = new Dialog(this, R.style.LogViewerTheme);
        dialog.setCanceledOnTouchOutside(false);
        LinearLayout content = new LinearLayout(this); content.setOrientation(LinearLayout.VERTICAL);
        content.setBackgroundColor(bg);
        content.setPadding(dp(4), dp(4), dp(4), dp(4));
        LinearLayout actions = bar();
        if (r.canDelete()) {
            // Use the ordinary MML button; disable it while the worker decides.
            Button remove = button("Delete", () -> {});
            remove.setOnClickListener(v -> {
                remove.setEnabled(false);
                logger.deleteEntry(row, error -> {
                    if (detailDialog != dialog || !visible) return;
                    if (error == null) dialog.dismiss();
                    else { remove.setEnabled(true); message(error); }
                });
            });
            weight(actions, remove);
        }
        // Device events are observations, not reminder material.
        if (r.canNotify()) {
            Button pin = button("Notify", () -> {});
            pin.setEnabled(false);
            weight(actions, pin);
            Reminders.submit(this, pins -> pins.contains(row.tag()), (selected, error) -> {
                if (detailDialog != dialog || !visible) return;
                if (error != null) { message(error); return; }
                final boolean wantReminder = !selected;
                pin.setText(wantReminder ? "Notify" : "Unnotify");
                pin.setEnabled(true);
                pin.setOnClickListener(v -> {
                    pin.setEnabled(false);
                    // Apply the command displayed, even if a shade action ran meanwhile.
                    Reminders.submit(this, pins -> wantReminder ? pins.pin(row) : pins.remove(row.tag()),
                            (shown, problem) -> {
                        if (detailDialog != dialog || !visible) return;
                        if (problem != null) { pin.setEnabled(true); message(problem); return; }
                        dialog.dismiss();
                        if (wantReminder && !shown) {
                            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REMINDER_PERMISSION);
                            else message("Reminder saved. Enable MML notifications and the Log reminders channel to show it.");
                        }
                    });
                });
            });
        }
        content.addView(actions);
        // The saved package is the durable, safe app-launch command. Resolve
        // the launcher again at the moment of the user's tap, not at capture.
        boolean canLaunch = launchIntent(r.pkg) != null;
        String appLabel = canLaunch ? appLabel(r.pkg) : r.pkg;
        boolean hasLiveAction = notification && !r.notificationKey.isEmpty();
        if (canLaunch) content.addView(button("Open app", () -> {
            if (launchRecordedApp(r.pkg, appLabel)) dialog.dismiss();
        }));
        String action = hasLiveAction ? "open notification" : "";
        if (canLaunch) action += (action.isEmpty() ? "launch " : "; otherwise launch ") + appLabel;
        String actionLine = notification || canLaunch
                ? "Tap action: " + (action.isEmpty() ? "none" : action) + "\n\n" : "";
        ScrollView scroll = new ScrollView(this); scroll.setBackgroundColor(bg);
        scroll.setFillViewport(true);
        TextView message = text(actionLine + r.displayTime(true) + "\n" + r.displayKind() + (r.pkg.isEmpty() ? "" : "\n" + r.pkg) + "\n\n" + r.title + "\n\n" + r.body, font);
        message.setTextIsSelectable(true);
        if (notification || canLaunch) {
            final boolean[] selectionOrHold = {false};
            message.setOnTouchListener((v, event) -> {
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN)
                    selectionOrHold[0] = message.hasSelection();
                else if (event.getActionMasked() == MotionEvent.ACTION_UP
                        && event.getEventTime() - event.getDownTime() >= ViewConfiguration.getLongPressTimeout())
                    selectionOrHold[0] = true;
                return false; // native scrolling and long-press selection
            });
            message.setOnClickListener(v -> {
                // A tap that dismisses an existing selection is not activation.
                boolean selecting = selectionOrHold[0] || message.hasSelection();
                selectionOrHold[0] = false;
                if (selecting || detailDialog != dialog || !dialog.isShowing()) return;
                boolean opened = notification
                        ? NotificationCapture.openOrLaunch(r, () -> launchRecordedApp(r.pkg, appLabel))
                        : launchRecordedApp(r.pkg, appLabel);
                if (opened) dialog.dismiss();
            });
        }
        scroll.addView(message, new ScrollView.LayoutParams(-1, -2));
        content.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        dialog.setContentView(content, new ViewGroup.LayoutParams(-1, -1));
        dialog.setOnDismissListener(d -> {
            if (detailDialog != dialog) return;
            detailDialog = null;
            if (visible && "Log".equals(screen)) {
                logger.setObserver(this);
                load(); // catch up once, preserving the existing list and anchor
            }
        });
        // Stop callbacks and invalidate any already queued page result. Do not
        // rebuild or clear the list: its existing position remains underneath.
        detailDialog = dialog;
        logger.clearObserver(this);
        generation++; refreshPending = false;
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(bg));
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            systemBars(window);
        }
        try {
            dialog.show();
            if (window != null) {
                window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
                systemBars(window);
            }
            if (notification || canLaunch) message.requestFocus(); // avoid a focus-only first tap on selectable text
        } catch (WindowManager.BadTokenException e) {
            closeDetail();
            if (visible && "Log".equals(screen)) { logger.setObserver(this); load(); }
        }
    }
    private int dialogTheme() { return logger.prefs.getBoolean("inverse", false)
            ? android.R.style.Theme_Material_Light_Dialog_Alert : android.R.style.Theme_Material_Dialog_Alert; }
    private void message(String s) {
        if (isFinishing() || isDestroyed()) return;
        LinearLayout content = new LinearLayout(this); content.setOrientation(LinearLayout.VERTICAL);
        content.setBackgroundColor(bg); content.addView(text(s, font));
        AlertDialog dialog = new AlertDialog.Builder(this, dialogTheme()).setView(content).create();
        content.addView(button("OK", dialog::dismiss));
        try {
            dialog.show();
            if (dialog.getWindow() != null) dialog.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(bg));
        } catch (WindowManager.BadTokenException ignored) {
            // Activity window disappeared before the asynchronous result arrived.
        }
    }
    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == REMINDER_PERMISSION && results.length > 0
                && results[0] == PackageManager.PERMISSION_GRANTED)
            Reminders.submit(this, Reminders::restore, null);
    }
    private Intent launchIntent(String pkg) {
        if (pkg.isEmpty() || getPackageName().equals(pkg)) return null;
        try { return getPackageManager().getLaunchIntentForPackage(pkg); }
        catch (RuntimeException e) { return null; }
    }
    private String appLabel(String pkg) {
        PackageManager pm = getPackageManager();
        try { return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString(); }
        catch (PackageManager.NameNotFoundException | RuntimeException e) { return pkg; }
    }
    private boolean launchRecordedApp(String pkg, String label) {
        Intent intent = launchIntent(pkg);
        return intent != null && launchApp(intent, pkg, label);
    }
    private boolean launchApp(Intent intent, String pkg, String label) {
        try { startActivity(intent); }
        catch (RuntimeException e) { message("Cannot launch this application."); return false; }
        returnToLog = true;
        notificationsOnly = true;
        logger.append(LogRecord.now(LogRecord.LAUNCH, pkg, label, ""));
        return true;
    }
    private static final class App {
        final String label, pkg, cls;
        App(String label, String pkg, String cls) { this.label = label; this.pkg = pkg; this.cls = cls; }
    }
    private void showApps() {
        base("Apps");
        PackageManager pm = getPackageManager();
        Intent query = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        ArrayList<App> apps = new ArrayList<>();
        for (ResolveInfo info : pm.queryIntentActivities(query, 0)) {
            if (info.activityInfo == null || getPackageName().equals(info.activityInfo.packageName)) continue;
            apps.add(new App(info.loadLabel(pm).toString(), info.activityInfo.packageName, info.activityInfo.name));
        }
        apps.sort(Comparator.comparing(a -> a.label, String.CASE_INSENSITIVE_ORDER));
        GridView grid = new GridView(this);
        grid.setNumColumns(GridView.AUTO_FIT); grid.setColumnWidth(dp(Math.max(72, font * 5.2f)));
        grid.setHorizontalSpacing(dp(3)); grid.setVerticalSpacing(dp(3)); grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setAdapter(new BaseAdapter() {
            public int getCount() { return apps.size(); }
            public Object getItem(int p) { return apps.get(p); }
            public long getItemId(int p) { return p; }
            public View getView(int p, View convert, ViewGroup parent) {
                TextView t = convert instanceof TextView ? (TextView) convert : text("", font);
                t.setText(apps.get(p).label); t.setGravity(Gravity.CENTER); t.setMinHeight(dp(56));
                t.setLines(2); t.setEllipsize(android.text.TextUtils.TruncateAt.END);
                // Two equal font-scaled lines for every brick, irrespective of label length.
                t.setLayoutParams(new android.widget.AbsListView.LayoutParams(-1,
                        Math.max(dp(56), 2 * t.getLineHeight() + dp(18))));
                if (convert == null) t.setBackground(outline(bg, fg));
                return t;
            }
        });
        grid.setOnItemClickListener((parent, view, p, id) -> {
            App a = apps.get(p);
            Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                    .setComponent(new ComponentName(a.pkg, a.cls)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            launchApp(intent, a.pkg, a.label);
        });
        grid.setOnItemLongClickListener((parent, view, p, id) -> {
            App a = apps.get(p);
            try { startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + a.pkg))); }
            catch (RuntimeException e) { message("Application settings are unavailable."); }
            return true;
        });
        root.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1f)); footer();
    }
    // Save a stable child anchor, not a raw pixel offset into resized text.
    private void rememberSettingsPosition(View preferred) {
        if (settingsScroll == null || settingsContent == null || restoringSettings || !settingsScroll.isLaidOut()) return;
        int y = settingsScroll.getScrollY();
        int index = preferred == null ? -1 : settingsContent.indexOfChild(preferred);
        if (index < 0) {
            index = 0;
            while (index + 1 < settingsContent.getChildCount() && settingsContent.getChildAt(index).getBottom() <= y) index++;
        }
        settingsAnchor = index;
        settingsOffset = settingsContent.getChildAt(index).getTop() - y;
    }
    private void restoreSettingsPosition(ScrollView scroll, LinearLayout content) {
        final int anchor = settingsAnchor, offset = settingsOffset;
        restoringSettings = true;
        scroll.getViewTreeObserver().addOnGlobalLayoutListener(new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
            public void onGlobalLayout() {
                scroll.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                if (settingsScroll != scroll) return;
                int index = Math.max(0, Math.min(anchor, content.getChildCount() - 1));
                scroll.scrollTo(0, Math.max(0, content.getChildAt(index).getTop() - offset));
                restoringSettings = false;
            }
        });
    }
    private void showSettings() {
        if ("Settings".equals(screen)) rememberSettingsPosition(null);
        renderSettings();
    }
    private void renderSettings() {
        base("Settings");
        ScrollView scroll = new ScrollView(this);
        LinearLayout settings = new LinearLayout(this); settings.setOrientation(LinearLayout.VERTICAL); scroll.addView(settings);
        settingsScroll = scroll; settingsContent = settings;
        settings.addView(text("Display", font));
        settings.addView(button("Invert colors", () -> {
            rememberSettingsPosition(null);
            logger.prefs.edit().putBoolean("inverse", !logger.prefs.getBoolean("inverse", false)).apply();
            renderSettings();
        }));
        settings.addView(text("Text size: " + (int) font + " sp", font));
        LinearLayout sizes = bar(); settingsSizes = sizes;
        weight(sizes, button("Smaller", () -> setFont(font - 1)));
        weight(sizes, button("Larger", () -> setFont(font + 1)));
        settings.addView(sizes);
        settings.addView(text("Log storage", font));
        settings.addView(button("Choose local log folder", this::pickFolder));
        settings.addView(button("Log limits", this::showLimits));
        settings.addView(button("Save pending log", () -> logger.save(error -> {
            if (visible) message(error == null ? "Pending log saved." : error);
        })));
        settings.addView(text("Android permissions", font));
        settings.addView(button("Notification access", () -> startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))));
        settings.addView(button("System brightness permission", () -> startActivity(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + getPackageName())))));
        settings.addView(button("Reminder notification permission", () -> {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REMINDER_PERMISSION);
            else startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
        }));
        settings.addView(button("Use MML as home screen", () -> {
            RoleManager role = getSystemService(RoleManager.class);
            if (role != null && role.isRoleAvailable(RoleManager.ROLE_HOME) && !role.isRoleHeld(RoleManager.ROLE_HOME))
                startActivityForResult(role.createRequestRoleIntent(RoleManager.ROLE_HOME), HOME_ROLE);
            else startActivity(new Intent(Settings.ACTION_HOME_SETTINGS));
        }));
        settings.addView(text("Reminders", font));
        settings.addView(button("Clear reminders", () -> Reminders.submit(this, Reminders::clear, (unused, error) -> {
            if (error != null && visible) message(error);
        })));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f)); footer();
        restoreSettingsPosition(scroll, settings);
    }
    private EditText limitField(LinearLayout box, String label, int value, boolean unlimited) {
        box.addView(text(label + (unlimited ? "; 0 = Unlimited" : ""), font));
        EditText input = new EditText(this);
        input.setTextColor(fg); input.setTextSize(font); input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_NUMBER); input.setText(Integer.toString(value));
        if (unlimited) input.setHint("0 = Unlimited");
        box.addView(input); return input;
    }
    private void showLimits() {
        Retention.Limits old = LogStore.limits(logger.prefs);
        LinearLayout content = new LinearLayout(this); content.setOrientation(LinearLayout.VERTICAL);
        content.setBackgroundColor(bg);
        ScrollView scroll = new ScrollView(this); scroll.addView(content);
        content.addView(text("When the Home memory budget is reached, only the oldest entries needed to fit new ones are saved. The previous saved log filename appears below the oldest Home entry. The oldest managed files expire at the total storage limit. Move backups outside this folder. Unsaved entries can be lost if Android stops MML without a shutdown notice.", font));
        EditText memory = limitField(content, "Home log memory (64-4096 KiB)", old.memoryKib, false);
        EditText file = limitField(content, "File size (64-65536 KiB)", old.fileKib, true);
        EditText total = limitField(content, "Total log size (1-4096 MiB)", old.totalMib, true);
        AlertDialog dialog = new AlertDialog.Builder(this, dialogTheme()).setView(scroll).create();
        content.addView(button("Cancel", dialog::dismiss));
        content.addView(button("Save limits", () -> {
            try {
                int a = Integer.parseInt(memory.getText().toString());
                int b = Integer.parseInt(file.getText().toString());
                int c = Integer.parseInt(total.getText().toString());
                Retention.Limits next = new Retention.Limits(a, b, c);
                if (a != next.memoryKib || b != next.fileKib || c != next.totalMib) throw new NumberFormatException();
                new AlertDialog.Builder(this, dialogTheme()).setMessage("Apply limits now? Expired managed log files will be permanently deleted.")
                        .setNegativeButton("Cancel", null).setPositiveButton("Apply", (confirm, which) -> {
                            logger.prefs.edit().putInt("memory_kib", a).putInt("file_kib", b)
                                    .putInt("total_mib", c).apply();
                            dialog.dismiss();
                            logger.applyLimits(error -> { if (error != null && visible) message(error); });
                        }).show();
            } catch (NumberFormatException e) { message("Enter whole numbers in the displayed ranges. Only disk limits allow 0 for Unlimited."); }
        }));
        dialog.show();
    }
    private void setFont(float value) {
        float next = Math.max(12, Math.min(30, value));
        if (next == font) return;
        rememberSettingsPosition(settingsSizes);
        logger.prefs.edit().putFloat("font", next).apply();
        renderSettings();
    }
    private void pickFolder() {
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
        startActivityForResult(picker, PICK_FOLDER);
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK_FOLDER || result != RESULT_OK || data == null || data.getData() == null) return;
        Uri tree = data.getData();
        if (!LogStore.localTree(tree)) { message("Choose a folder on local device storage or SD card, not a cloud provider."); return; }
        int granted = data.getFlags() & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        if (granted != (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION)) {
            message("Read and write access to the log folder is required."); return;
        }
        try {
            getContentResolver().takePersistableUriPermission(tree, granted);
            logger.prefs.edit().putString("folder", tree.toString()).apply();
            logger.applyLimits(error -> { if (error != null && visible) message(error); });
            logger.startSession();
            showSettings();
        } catch (RuntimeException e) { message("Cannot retain permission for this folder."); }
    }
    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (!"Log".equals(screen) || logList == null) return super.dispatchTouchEvent(event);
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            int[] loc = new int[2]; logList.getLocationOnScreen(loc);
            tracking = event.getRawY() >= loc[1] && event.getRawY() < loc[1] + logList.getHeight();
            canceledSwipe = swiping = false; downX = event.getRawX(); downY = event.getRawY();
        } else if (action == MotionEvent.ACTION_POINTER_DOWN) {
            tracking = false;
            if (swiping) { resetBrightnessPreview(); swiping = false; canceledSwipe = true; return true; }
            if (canceledSwipe) return true;
        } else if (canceledSwipe) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) canceledSwipe = false;
            return true;
        } else if (action == MotionEvent.ACTION_MOVE && tracking) {
            float dx = event.getRawX() - downX, dy = event.getRawY() - downY;
            int slop = ViewConfiguration.get(this).getScaledTouchSlop();
            if (!swiping && Math.abs(dy) > slop && Math.abs(dy) >= Math.abs(dx)) tracking = false;
            if (tracking && !swiping && Math.abs(dx) > slop && Math.abs(dx) > 1.5f * Math.abs(dy)) {
                if (!Settings.System.canWrite(this)) { tracking = false; return super.dispatchTouchEvent(event); }
                swiping = true;
                startingBrightness = Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128);
                MotionEvent cancel = MotionEvent.obtain(event); cancel.setAction(MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(cancel); cancel.recycle();
            }
            if (swiping) {
                // Preview on this window only. Commit system brightness once at finger-up.
                int level = brightness(dx);
                android.view.WindowManager.LayoutParams params = getWindow().getAttributes();
                params.screenBrightness = level / 255f; getWindow().setAttributes(params);
                return true;
            }
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (swiping) {
                if (action == MotionEvent.ACTION_UP) {
                    try {
                        boolean ok = Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
                        ok = Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, brightness(event.getRawX() - downX)) && ok;
                        if (!ok) message("Android did not accept the brightness change.");
                    } catch (RuntimeException e) { message("Android did not accept the brightness change."); }
                }
                resetBrightnessPreview();
                tracking = swiping = false; return true;
            }
            tracking = false;
        }
        return super.dispatchTouchEvent(event);
    }
    private void resetBrightnessPreview() {
        android.view.WindowManager.LayoutParams params = getWindow().getAttributes();
        params.screenBrightness = -1f; getWindow().setAttributes(params);
    }
    private int brightness(float dx) {
        float width = Math.max(1, getResources().getDisplayMetrics().widthPixels);
        return Math.max(1, Math.min(255, Math.round(startingBrightness + dx / (width * 0.70f) * 254f)));
    }
}
