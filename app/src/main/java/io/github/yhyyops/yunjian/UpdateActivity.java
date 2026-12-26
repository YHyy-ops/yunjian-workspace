package io.github.yhyyops.yunjian;

import static io.github.yhyyops.yunjian.Support.*;

import android.app.Activity;
import android.content.*;
import android.content.pm.*;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.lang.ref.WeakReference;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import org.json.JSONObject;

/** A foreground-only, user-initiated self update shared by the WebView and basic editors. */
public final class UpdateActivity extends Activity {
    private static final int SOURCES = 401;
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static WeakReference<UpdateActivity> active = new WeakReference<>(null);
    private final Handler ui = new Handler(Looper.getMainLooper());
    private JSONObject release;
    private long current;
    private int session = -1;
    private TransferControl transfer;
    private File verified;
    private boolean foreground, waitingForPermission;
    private Runnable whenVisible;
    private TextView title, detail, percent;
    private Button secondary, primary;
    private ProgressBar bar;

    static UpdateActivity find(int id) {
        UpdateActivity a = active.get();
        return a != null && a.session == id && !a.gone() ? a : null;
    }

    private boolean gone() { return isFinishing() || isDestroyed(); }

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        setFinishOnTouchOutside(false);
        try {
            PackageInfo local = getPackageManager().getPackageInfo(getPackageName(), 0);
            current = local.getLongVersionCode();
            release = Hub.updateInfo(new JSONObject(getIntent().getStringExtra("release")), current);
            if (!release.getBoolean("newer")) { finish(); return; }
        } catch (Exception e) { finish(); return; }
        if (active.get() != null && !active.get().gone()) { finish(); return; }
        active = new WeakReference<>(this);
        layout();
        if (Build.VERSION.SDK_INT >= 33)
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::back);
        if (saved == null) download();
        else {
            // A process restart must never initiate an installation by itself.
            int old = saved.getInt("session", -1);
            if (old >= 0 && old == AndroidUpdate.pending(this)) AndroidUpdate.abandon(this, old);
            failure("更新已中断，原版本仍可正常使用。");
        }
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("session", session);
    }

    @Override protected void onResume() {
        super.onResume();
        foreground = true;
        Runnable task = whenVisible;
        whenVisible = null;
        if (task != null && !gone()) task.run();
    }

    @Override protected void onPause() { foreground = false; super.onPause(); }

    private void inForeground(Runnable task) {
        if (gone()) return;
        if (foreground) task.run();
        else whenVisible = task;
    }

    private void discardFile() {
        File file = verified;
        verified = null;
        if (file != null) IO.execute(() -> cleanTemp(file));
    }

    @Override protected void onDestroy() {
        if (active.get() == this) active.clear();
        if (transfer != null) transfer.cancel();
        whenVisible = null;
        discardFile();
        super.onDestroy();
    }

    @Override public void onBackPressed() { back(); }
    private void back() {
        if (transfer == null) { finish(); return; }
        transfer.cancel();
        showStatus("正在取消", "正在清理更新文件…", true);
        secondary.setEnabled(false);
    }

    private void download() {
        if (transfer != null || gone()) return;
        if (MainActivity.downloading()) { failure("请先完成或取消仓库下载。"); return; }
        discardFile();
        TransferControl control = new TransferControl();
        transfer = control;
        showStatus("正在下载更新", "正在连接 GitHub…", true);
        actions("取消下载", this::back, null, null);
        IO.execute(() -> {
            File apk = null;
            String error = null;
            try {
                control.start();
                long[] last = {-1};
                apk = ReleaseDownload.fetch(release, current, AndroidUpdate.cache(this), control, (done, total) -> {
                    long n = 100 * done / total;
                    if (n != last[0]) {
                        last[0] = n;
                        ui.post(() -> {
                            if (gone() || transfer != control || control.cancelled()) return;
                            bar.setIndeterminate(false);
                            bar.setProgress((int)n);
                            percent.setText(n + "%");
                            detail.setText(String.format(Locale.ROOT, "%.2f / %.2f MB", done / 1048576.0, total / 1048576.0));
                        });
                    }
                });
                ui.post(() -> {
                    if (gone() || transfer != control || control.cancelled()) return;
                    showStatus("正在校验安装包", "正在核对版本、包名和应用签名…", true);
                    secondary.setText("取消更新");
                });
                control.check();
                AndroidUpdate.verify(this, apk, release);
            } catch (Exception | LinkageError e) { error = reason(e); }
            finally { control.finish(); }
            final File file = apk;
            final String issue = error;
            if (issue != null || control.cancelled()) {
                if (file != null) cleanTemp(file);
            }
            ui.post(() -> {
                if (gone() || control.cancelled() || transfer != control) {
                    if (file != null) IO.execute(() -> cleanTemp(file));
                    if (!gone()) finish();
                    return;
                }
                transfer = null;
                if (issue != null) { failure(issue); return; }
                verified = file;
                inForeground(this::install);
            });
        });
    }

    private void install() {
        if (gone() || waitingForPermission || transfer != null || session >= 0) return;
        if (verified == null || !verified.isFile()) { failure("安装包已被系统清理，请重新下载。"); return; }
        try {
            if (!getPackageManager().canRequestPackageInstalls()) {
                showStatus("需要安装权限", "请允许云笺安装应用，返回后将继续这次更新。", false);
                actions("取消更新", this::back, "去设置", this::install);
                waitingForPermission = true;
                startActivityForResult(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + getPackageName())), SOURCES);
                return;
            }
        } catch (RuntimeException e) {
            waitingForPermission = false;
            failure("无法打开安装权限页面。请在系统设置中允许云笺安装应用，再重试。");
            return;
        }
        showStatus("正在准备更新", "校验通过，正在将安装包交给安卓…", true);
        actions("取消更新", this::back, null, null);
        File apk = verified;
        verified = null;
        TransferControl control = new TransferControl();
        transfer = control;
        IO.execute(() -> {
            int staged = -1;
            String error = null;
            try {
                control.start();
                staged = AndroidUpdate.stage(this, apk, release, control);
            } catch (Exception | LinkageError e) { error = reason(e); }
            finally { control.finish(); cleanTemp(apk); }
            final int id = staged;
            final String issue = error;
            ui.post(() -> {
                if (gone() || control.cancelled() || transfer != control || !foreground) {
                    AndroidUpdate.abandon(this, id);
                    transfer = null;
                    if (!gone()) {
                        if (control.cancelled()) finish();
                        else failure("更新已暂停。请保持云笺在前台并重试。");
                    }
                    return;
                }
                transfer = null;
                if (issue != null) { failure(issue); return; }
                if (MainActivity.downloading()) {
                    AndroidUpdate.abandon(this, id);
                    failure("请先完成或取消仓库下载。");
                    return;
                }
                session = id;
                showStatus("正在安装更新", "若安卓提示确认，请点「更新」。安装后可重新打开云笺。", true);
                actions("关闭窗口", this::finish, null, null);
                try { AndroidUpdate.commit(this, session, release.optLong("versionCode")); }
                catch (Exception | LinkageError e) { failure(reason(e)); }
            });
        });
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != SOURCES || !waitingForPermission) return;
        waitingForPermission = false;
        try {
            if (getPackageManager().canRequestPackageInstalls()) inForeground(this::install);
            else {
                showStatus("尚未允许安装", "安装包已校验。允许云笺安装应用后可以继续，取消会清理安装包。", false);
                actions("取消更新", this::back, "去设置", this::install);
            }
        } catch (RuntimeException e) { failure("无法检查安装权限，请在系统设置中允许云笺安装应用。"); }
    }

    void result(int status, Intent callback) {
        switch (status) {
            case PackageInstaller.STATUS_PENDING_USER_ACTION:
                Intent confirm = callback.getParcelableExtra(Intent.EXTRA_INTENT);
                if (confirm == null) { failure("无法打开安卓安装页面，请重试。"); return; }
                inForeground(() -> {
                    showStatus("等待系统确认", "请在安卓安装页面确认更新。", false);
                    actions("取消更新", () -> { AndroidUpdate.abandon(this, session); finish(); },
                            "继续安装", () -> confirm(confirm));
                    confirm(confirm);
                });
                break;
            case PackageInstaller.STATUS_SUCCESS:
                showStatus("更新完成", "重新打开云笺即可使用新版本。", false);
                actions("完成", this::finish, null, null);
                break;
            case PackageInstaller.STATUS_FAILURE_ABORTED: failure("已取消安装，原版本和本机文件已保留。"); break;
            case PackageInstaller.STATUS_FAILURE_STORAGE: failure("安卓报告安装空间不足，请释放空间后重试。"); break;
            case PackageInstaller.STATUS_FAILURE_BLOCKED: failure("系统阻止了安装，请检查安装权限或设备管理限制。"); break;
            case PackageInstaller.STATUS_FAILURE_CONFLICT: failure("安装包与当前版本冲突。请保留原应用，核对版本和签名。"); break;
            default: failure("安卓未完成安装，请重新检查更新。请勿卸载原应用。");
        }
    }

    private void confirm(Intent intent) {
        try { startActivity(intent); }
        catch (RuntimeException e) { failure("无法打开安卓安装页面，请重试。"); }
    }

    private static String reason(Throwable e) {
        if (e instanceof SecurityException) return "系统没有允许安装，请检查云笺的安装权限。";
        return safeError(e);
    }

    private void failure(String issue) {
        AndroidUpdate.abandon(this, session);
        session = -1;
        discardFile();
        whenVisible = null;
        showStatus("未完成更新", issue, false);
        actions("关闭", this::finish, "重试", this::download);
    }

    private void showStatus(String label, String message, boolean spinning) {
        title.setText(label);
        percent.setText("");
        detail.setText(message);
        bar.setVisibility(spinning ? View.VISIBLE : View.GONE);
        if (spinning) bar.setIndeterminate(true);
    }

    private void actions(String left, Runnable close, String right, Runnable proceed) {
        secondary.setText(left);
        secondary.setEnabled(true);
        secondary.setOnClickListener(v -> close.run());
        primary.setVisibility(proceed == null ? View.GONE : View.VISIBLE);
        primary.setText(right);
        primary.setOnClickListener(proceed == null ? null : v -> proceed.run());
    }

    private int dp(int n) { return Math.round(getResources().getDisplayMetrics().density * n); }
    private GradientDrawable panel(int color, int radius) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(radius));
        return bg;
    }
    private TextView label(String value, int size, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextSize(size);
        v.setTextColor(color);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        return v;
    }
    private Button action(int color, int background) {
        Button b = new Button(this);
        b.setBackground(panel(background, 10));
        b.setTextColor(color);
        b.setMinHeight(dp(46));
        b.setMinWidth(dp(90));
        b.setPadding(dp(16), dp(6), dp(16), dp(6));
        b.setTextSize(14);
        return b;
    }

    private void layout() {
        boolean dark = getIntent().getBooleanExtra("dark", false);
        int ink = dark ? 0xffedf1ff : 0xff1b263e, muted = dark ? 0xffbdc7dd : 0xff586786;
        int accent = dark ? 0xffaab5ff : 0xff235ae6;
        ScrollView scroll = new ScrollView(this);
        scroll.setBackground(panel(dark ? 0xff1c2335 : Color.WHITE, 20));
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(24), dp(24), dp(24), dp(22));
        scroll.addView(column);
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        ImageView icon = new ImageView(this);
        icon.setImageResource(getApplicationInfo().icon);
        top.addView(icon, dp(40), dp(40));
        TextView brand = label("云笺 Workspace  ·  " + release.optString("versionName"), 15, muted, true);
        brand.setPadding(dp(12), 0, 0, 0);
        top.addView(brand);
        column.addView(top);
        LinearLayout headline = new LinearLayout(this);
        headline.setPadding(0, dp(20), 0, dp(8));
        headline.setGravity(Gravity.CENTER_VERTICAL);
        title = label("", 21, ink, true);
        title.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        headline.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        percent = label("", 16, accent, true);
        headline.addView(percent);
        column.addView(headline);
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        column.addView(bar, -1, dp(15));
        detail = label("", 15, muted, false);
        detail.setLineSpacing(dp(5), 1);
        detail.setPadding(0, dp(6), 0, dp(22));
        column.addView(detail);
        LinearLayout buttons = new LinearLayout(this);
        buttons.setGravity(Gravity.END);
        secondary = action(accent, dark ? 0xff2b355b : 0xffedf4ff);
        primary = action(Color.WHITE, 0xff235ae6);
        buttons.addView(secondary);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
        params.leftMargin = dp(10);
        buttons.addView(primary, params);
        column.addView(buttons);
        setContentView(scroll);
        resize();
    }

    private void resize() {
        int width = getResources().getConfiguration().screenWidthDp;
        getWindow().setLayout(dp(Math.min(460, Math.max(240, width - 36))), WindowManager.LayoutParams.WRAP_CONTENT);
    }
    @Override public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        resize();
    }
}
