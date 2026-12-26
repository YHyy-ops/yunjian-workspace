package io.github.yhyyops.yunjian;

import static io.github.yhyyops.yunjian.Support.*;

import android.annotation.SuppressLint;
import android.app.*;
import android.content.*;
import android.content.pm.PackageInfo;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Insets;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import java.io.*;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.*;
import org.json.*;

public class MainActivity extends Activity {
    private static final ExecutorService requests = Executors.newSingleThreadExecutor();
    private static volatile Workbench workbench;
    private static final int EXPORT = 101, IMPORT = 102;
    private static final int NATIVE_EXPORT = -2, NATIVE_IMPORT = -3;
    private WebView web;
    private FrameLayout container;
    private Transfer pending;
    private boolean ready, darkTheme, resumed;
    private BasicEditor basic;
    private BasicEditor.Place pendingPlace;
    private StartupGuard startup;
    private Button alternate;
    private BayView launch;
    private AccessDialog access;
    // Dialogs have independent windows. A theme overlay can replace an Activity
    // even when it handles orientation, keyboard and screen size itself.
    private final Set<Dialog> windows = Collections.newSetFromMap(new WeakHashMap<>());

    <D extends Dialog> D own(D window) {
        window.setOwnerActivity(this);
        windows.add(window);
        return window;
    }

    AlertDialog.Builder alert(String title) {
        return new AlertDialog.Builder(this) {
            @Override public AlertDialog create() { return own(super.create()); }
        }.setTitle(title);
    }


    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        // Android clears the non-configuration instance in performResume.
        // Capture it before scheduling any work, even on a warm start.
        Object previous = getLastNonConfigurationInstance();
        if (previous instanceof BasicEditor.Place) pendingPlace = (BasicEditor.Place)previous;
        boolean nativeStart = this instanceof QuickEditActivity || pendingPlace != null;
        container = new FrameLayout(this);
        container.setBackgroundColor(0xfff3f8fd);
        setContentView(container);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            getWindow().setStatusBarColor(Color.TRANSPARENT);
            getWindow().setNavigationBarColor(Color.TRANSPARENT);
            container.setOnApplyWindowInsetsListener((v, insets) -> {
                Insets size = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime() | WindowInsets.Type.displayCutout());
                v.setPadding(size.left, size.top, size.right, size.bottom);
                return WindowInsets.CONSUMED;
            });
        }
        if (Build.VERSION.SDK_INT >= 33)
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::goBack);
        launch = new BayView(this, true);
        container.addView(launch);
        requests.execute(() -> {
            try {
                if (workbench == null) {
                    PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
                    boolean updated = AndroidUpdate.recover(getApplicationContext(), info.getLongVersionCode());
                    if (updated) runOnUiThread(() -> {
                        if (!gone()) Toast.makeText(this, "云笺已更新到 " + info.versionName, Toast.LENGTH_LONG).show();
                    });
                    workbench = new Workbench(getFilesDir(), new Hub(new KeyVault(getApplicationContext())),
                            info.versionName, info.getLongVersionCode());
                }
                startup = new StartupGuard(getNoBackupFilesDir());
                StartupGuard.Mode mode = startup.begin(nativeStart);
                runOnUiThread(() -> {
                    if (gone()) return;
                    switch (mode) {
                        case SHORTCUT: basic(pendingPlace == null ? "" : pendingPlace.reason); break;
                        case RECOVERY:
                            basic("上次完整模式启动中断，已打开基础编辑器。可在更新系统 WebView 后点「完整模式」重试。");
                            break;
                        case NO_STORAGE: basic("无法记录启动状态，请检查设备的可用空间。"); break;
                        default: load();
                    }
                });
                registerShortcut();
            } catch (Exception | LinkageError e) {
                runOnUiThread(() -> failed(safeError(e)));
            }
        });
    }

    private void registerShortcut() {
        try {
            android.content.pm.ShortcutManager manager = getSystemService(android.content.pm.ShortcutManager.class);
            if (manager != null && manager.getDynamicShortcuts().isEmpty()) {
                Intent launch = new Intent(this, QuickEditActivity.class).setAction(Intent.ACTION_VIEW);
                android.content.pm.ShortcutInfo item = new android.content.pm.ShortcutInfo.Builder(this, "basic")
                        .setShortLabel("基础编辑器")
                        .setIcon(android.graphics.drawable.Icon.createWithResource(this, getApplicationInfo().icon))
                        .setIntent(launch).build();
                manager.addDynamicShortcuts(java.util.Collections.singletonList(item));
            }
        } catch (RuntimeException ignored) { /* Not every launcher implements app shortcuts. */ }
    }

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    private boolean gone() { return isDestroyed() || isFinishing(); }
    boolean isReady() { return ready; }

    private void trace(String message) {
        if ((getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0)
            android.util.Log.d("Yunjian", message);
    }

    void retryFullMode() {
        requests.execute(() -> {
            boolean cleared = startup.clear();
            runOnUiThread(() -> {
                if (gone()) return;
                if (!cleared) {
                    Toast.makeText(this, "无法重试，请检查设备可用空间", Toast.LENGTH_LONG).show();
                } else if (this instanceof QuickEditActivity) {
                    startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
                    finish();
                } else recreate();
            });
        });
    }

    void onLocalPage(WebView page) {
        // A slow WebView is allowed to finish naturally. No fixed timer can replace a working page.
        if (gone() || page != web) return;
        trace("Local document loaded");
        page.evaluateJavascript("typeof window.Yunjian + ':' + typeof window.yunjianReply", result -> {
            if (page == web && !gone() && !ready && !"\"object:function\"".equals(result))
                failed("无法启动本地编辑器，请更新系统 WebView 或系统浏览器后重试。");
        });
    }

    private void closeWeb() {
        WebView previous = web;
        ready = false;
        web = null;
        alternate = null;
        launch = null;
        container.removeAllViews();
        if (previous != null) previous.destroy();
    }

    private void basic(String message) {
        if (gone() || basic != null || workbench == null) return;
        closeWeb();
        theme(false);
        basic = new BasicEditor(this, workbench, requests, container, message);
        basic.start(pendingPlace);
        pendingPlace = null;
    }

    void failed(String message) {
        if (gone() || basic != null) return;
        if (workbench != null) {
            basic(message);
            return;
        }
        trace(message);
        TextView text = new TextView(this);
        text.setText("云笺 Workspace\n\n" + message + "\n\n轻点重试");
        text.setGravity(Gravity.CENTER);
        text.setPadding(dp(20), 0, dp(20), 0);
        text.setOnClickListener(v -> recreate());
        closeWeb();
        container.addView(text);
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void load() {
        if (gone()) return;
        try { web = new WebView(this); }
        catch (RuntimeException | LinkageError ex) { failed("无法启动 Android System WebView，请在系统中启用或更新它。"); return; }
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setAllowFileAccessFromFileURLs(false);
        s.setAllowUniversalAccessFromFileURLs(false);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setSupportMultipleWindows(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);
        s.setGeolocationEnabled(false);
        // AssetClient rejects all non-bundled requests before any network fallback.
        // WebView's global blockNetworkLoads can also reject our virtual HTTPS origin.
        s.setTextZoom(100);
        web.setWebViewClient(new AssetClient(this, workbench));
        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onConsoleMessage(ConsoleMessage msg) {
                if (msg.messageLevel() == ConsoleMessage.MessageLevel.ERROR)
                    trace("Local script error on line " + msg.lineNumber());
                return true;
            }
        });
        web.addJavascriptInterface(new Bridge(), "Yunjian");
        web.setBackgroundColor(0xfff3f8fd);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        // Keep the native coast above the renderer until the first real shelf
        // can be drawn. Do not wait for an animation or a network transaction.
        container.addView(web, 0);
        web.loadUrl(AssetClient.ROOT + "index.html");
        // On slow devices the user can choose a native editing session while WebView starts.
        container.postDelayed(() -> {
            if (gone() || ready || web == null || basic != null) return;
            alternate = new Button(this);
            BayDialog.styleButton(alternate, BayDialog.BLUE, 0xfaffffff);
            alternate.setPadding(dp(22), 0, dp(22), 0);
            alternate.setElevation(dp(3));
            alternate.setText("打开基础编辑器");
            alternate.setOnClickListener(v -> basic(""));
            FrameLayout.LayoutParams pos = new FrameLayout.LayoutParams(-2, dp(48), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            pos.bottomMargin = dp(28);
            container.addView(alternate, pos);
            if (BayView.motion(this)) {
                alternate.setAlpha(0);
                alternate.animate().alpha(1).setDuration(180).start();
            }
        }, 12000);
    }

    private void revealShelf(WebView page) {
        BayView scene = launch;
        if (scene == null || page != web || gone()) return;
        launch = null;
        if (BayView.motion(this))
            scene.animate().alpha(0).setDuration(180).withEndAction(() -> container.removeView(scene)).start();
        else container.removeView(scene);
    }

    private void theme(boolean dark) {
        darkTheme = dark;
        int color = dark ? 0xff151a26 : 0xffffffff;
        container.setBackgroundColor(color);
        if (Build.VERSION.SDK_INT >= 30) {
            int flags = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            WindowInsetsController ctl = getWindow().getInsetsController();
            if (ctl != null) ctl.setSystemBarsAppearance(dark ? 0 : flags, flags);
        } else {
            getWindow().setStatusBarColor(color);
            getWindow().setNavigationBarColor(color);
            getWindow().getDecorView().setSystemUiVisibility(dark ? 0 :
                    View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
    }

    private void goBack() {
        if (basic != null) {
            if (!basic.back()) {
                if (this instanceof QuickEditActivity) finish();
                else moveTaskToBack(true);
            }
            return;
        }
        if (web == null || !ready) { moveTaskToBack(true); return; }
        web.evaluateJavascript("!!(window.yunjianBack && window.yunjianBack())", used -> {
            if (!"true".equals(used) && !gone()) moveTaskToBack(true);
        });
    }
    @Override public void onBackPressed() { goBack(); }
    @Override protected void onPause() {
        resumed = false;
        if (web != null) { web.evaluateJavascript("window.dispatchEvent(new Event('yj-pause'))", null); web.onPause(); }
        super.onPause();
    }
    @Override protected void onResume() { super.onResume(); resumed = true; if (web != null) web.onResume(); }
    @Override public Object onRetainNonConfigurationInstance() {
        return basic == null ? pendingPlace : basic.retain();
    }

    @Override public void onConfigurationChanged(android.content.res.Configuration config) {
        super.onConfigurationChanged(config);
        for (Dialog d : new ArrayList<>(windows))
            if (d instanceof BayDialog && d.isShowing()) ((BayDialog)d).resize();
    }
    @Override protected void onDestroy() {
        for (Dialog d : new ArrayList<>(windows))
            if (d.isShowing()) d.dismiss();
        windows.clear();
        access = null;
        if (web != null) {
            web.removeJavascriptInterface("Yunjian");
            container.removeView(web);
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }

    private void deliver(int id, JSONObject result, Throwable err) {
        if (id < 0) {
            runOnUiThread(() -> {
                if (gone()) return;
                if (err != null) Toast.makeText(this, safeError(err), Toast.LENGTH_LONG).show();
                else if (id == NATIVE_IMPORT && basic != null && !result.optBoolean("cancelled"))
                    basic.imported(result.optString("path"));
            });
            return;
        }
        int status = err instanceof Problem ? ((Problem)err).status : 500;
        JSONObject envelope = err == null ? json("result", result) : json("status", status, "error", safeError(err));
        String quoted = JSONObject.quote(envelope.toString()).replace("\u2028", "\\u2028").replace("\u2029", "\\u2029");
        runOnUiThread(() -> {
            if (!gone() && web != null)
                web.evaluateJavascript("window.yunjianReply && window.yunjianReply(" + id + "," + quoted + ")", null);
        });
    }

    private final class Bridge {
        @JavascriptInterface public void appearance(boolean dark) {
            runOnUiThread(() -> { if (!gone() && web != null) theme(dark); });
        }

        @JavascriptInterface public void motion(boolean enabled) {
            getSharedPreferences("appearance", MODE_PRIVATE).edit().putBoolean("motion", enabled).apply();
        }

        @JavascriptInterface public void homeReady() {
            runOnUiThread(() -> {
                if (gone() || web == null || ready) return;
                ready = true;
                if (alternate != null) container.removeView(alternate);
                alternate = null;
                requests.execute(() -> {
                    if (!startup.clear()) trace("Could not clear startup marker");
                });
                WebView page = web;
                // Some OEM renderers can drop a visual-state callback while
                // backgrounded. The guard has already been cleared above.
                container.postDelayed(() -> revealShelf(page), 450);
                page.postVisualStateCallback(1, new WebView.VisualStateCallback() {
                    @Override public void onComplete(long id) { revealShelf(page); }
                });
                trace("UI ready");
            });
        }

        @JavascriptInterface public void call(int id, String route, String arguments) {
            if ("cancelImport".equals(route)) {
                try {
                    require(arguments != null && arguments.length() < 2048, 400, "下载任务无效");
                    String ticket = new JSONObject(arguments).getJSONObject("params").getString("job");
                    deliver(id, workbench.cancelImport(ticket), null);
                } catch (Exception e) { deliver(id, null, e); }
                return;
            }
            requests.execute(() -> {
                try {
                    require(arguments != null && arguments.length() < 13 * 1024 * 1024, 413, "请求过大，请另存到本机");
                    JSONObject req = new JSONObject(arguments);
                    JSONObject q = req.getJSONObject("params"), body = req.getJSONObject("body");
                    switch (route) {
                        case "updateNow":
                            requestUpdate(body.getLong("versionCode"), id);
                            return;
                        case "account":
                            runOnUiThread(() -> { if (!gone()) account(id); });
                            return;
                        case "disconnect":
                            workbench.signOut();
                            deliver(id, json("ok", true), null);
                            return;
                        case "export": case "importFile":
                            Transfer transfer = new Transfer(id, route.equals("importFile"), q, body);
                            runOnUiThread(() -> choose(transfer));
                            return;
                        default: deliver(id, workbench.request(route, q, body), null);
                    }
                } catch (Exception | LinkageError e) { deliver(id, null, e); }
            });
        }
    }

    static boolean downloading() { return workbench != null && workbench.downloading(); }

    void requestUpdate(long code, int id) {
        requests.execute(() -> {
            try {
                JSONObject release = workbench.takeUpdate(code);
                runOnUiThread(() -> {
                    if (gone()) return;
                    try {
                        require(resumed && pending == null && (id < 0 ? basic != null :
                                hasWindowFocus() && ready && web != null && (AssetClient.ROOT + "index.html").equals(web.getUrl())),
                                409, "请在首页重新检查更新");
                        startActivity(new Intent(this, UpdateActivity.class).putExtra("release", release.toString())
                                .putExtra("dark", darkTheme));
                        deliver(id, json("started", true), null);
                    } catch (Exception | LinkageError e) { deliver(id, null, e); }
                });
            } catch (Exception | LinkageError e) { deliver(id, null, e); }
        });
    }

    void connectBasic(Runnable connected) { account(-1, connected); }

    private void account(int id) { account(id, null); }

    private void account(int id, Runnable connected) {
        if (access != null || gone()) {
            deliver(id, json("cancelled", true), null);
            return;
        }
        access = new AccessDialog(this, workbench, requests, ok -> {
            if (gone()) return;
            if (connected != null) {
                if (ok) connected.run();
            } else deliver(id, ok ? json("ok", true) : json("cancelled", true), null);
        });
        access.setOnDismissListener(d -> access = null);
        access.show();
    }

    private static final class Transfer {
        final int id;
        final boolean importing;
        final String repo, name;
        final Path original;
        final String draft;
        Transfer(int id, boolean importing, JSONObject args, JSONObject body) throws Exception {
            this.id = id;
            this.importing = importing;
            repo = args.optString("repo");
            draft = body.has("text") ? body.getString("text") : null;
            String path = args.optString("path");
            name = path.substring(path.lastIndexOf('/') + 1);
            if (importing || draft == null) {
                LocalFiles local = workbench.files(repo);
                original = importing ? null : local.existing(path);
            } else {
                require(LocalFiles.permitted(name), 400, "文件名无效");
                original = null;
            }
        }
    }

    void exportText(String repo, String path, String text) {
        try { choose(new Transfer(-1, false, json("repo", repo, "path", path), json("text", text))); }
        catch (Exception e) { deliver(-1, null, e); }
    }

    void nativeFile(String repo, String path) {
        boolean importing = path == null;
        int id = importing ? NATIVE_IMPORT : NATIVE_EXPORT;
        requests.execute(() -> {
            try {
                Transfer t = new Transfer(id, importing, json("repo", repo, "path", importing ? "" : path), json());
                runOnUiThread(() -> choose(t));
            } catch (Exception e) { deliver(id, null, e); }
        });
    }

    private void exported(Transfer t, Uri uri) {
        if (gone()) return;
        String mime = AssetClient.mime(t.name);
        if (t.id != NATIVE_EXPORT || !(mime.equals("application/pdf") || mime.startsWith("image/") ||
                mime.startsWith("text/") || mime.equals("application/msword") ||
                mime.startsWith("application/vnd.openxmlformats-officedocument.") || mime.startsWith("application/vnd.ms-"))) {
            Toast.makeText(this, "已导出 " + t.name, Toast.LENGTH_SHORT).show();
            return;
        }
        alert("已导出文件")
            .setMessage(t.name + "\n\n可用其他应用打开这份副本。在外部修改副本不会更改仓库原文件。")
            .setNegativeButton("完成", null).setPositiveButton("打开副本", (d, w) -> {
                Intent view = new Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                try { startActivity(Intent.createChooser(view, "打开副本")); }
                catch (RuntimeException e) { Toast.makeText(this, "文件已保存，请用文件管理器打开", Toast.LENGTH_LONG).show(); }
            }).show();
    }

    private void choose(Transfer t) {
        if (gone()) return;
        if (pending != null) { deliver(t.id, null, new Problem(409, "请先结束上次文件操作")); return; }
        pending = t;
        Intent i = new Intent(t.importing ? Intent.ACTION_OPEN_DOCUMENT : Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(t.importing ? "*/*" : AssetClient.mime(t.name));
        if (!t.importing) i.putExtra(Intent.EXTRA_TITLE, t.name);
        try { startActivityForResult(i, t.importing ? IMPORT : EXPORT); }
        catch (RuntimeException e) { pending = null; deliver(t.id, null, new Problem(500, "未找到系统文件管理器")); }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (pending == null || (request != EXPORT && request != IMPORT)) return;
        Transfer t = pending;
        pending = null;
        Uri uri = data == null ? null : data.getData();
        if (result != RESULT_OK || uri == null || !"content".equals(uri.getScheme())) {
            deliver(t.id, json("cancelled", true), null);
            return;
        }
        requests.execute(() -> {
            try {
                ContentResolver cr = getContentResolver();
                if (t.importing) {
                    String name;
                    try (Cursor cursor = cr.query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                        require(cursor != null && cursor.moveToFirst(), 400, "无法读取文件名");
                        name = cursor.getString(0);
                    }
                    try (InputStream in = cr.openInputStream(uri)) {
                        require(in != null, 400, "无法读取文件");
                        deliver(t.id, workbench.importFile(t.repo, name, in), null);
                    }
                } else {
                    try (OutputStream out = cr.openOutputStream(uri, "wt")) {
                        require(out != null, 400, "无法写入文件");
                        if (t.draft != null) out.write(t.draft.getBytes(UTF8));
                        else Files.copy(t.original, out);
                    }
                    deliver(t.id, json("ok", true), null);
                    runOnUiThread(() -> exported(t, uri));
                }
            } catch (Exception e) { deliver(t.id, null, e); }
        });
    }
}
