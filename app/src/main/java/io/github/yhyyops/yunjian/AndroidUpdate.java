package io.github.yhyyops.yunjian;

import static io.github.yhyyops.yunjian.Support.*;

import android.app.PendingIntent;
import android.content.*;
import android.content.pm.*;
import android.os.Build;
import java.io.*;
import org.json.JSONObject;

/** Only accepts a strictly newer, single-APK build signed by the currently installed app. */
final class AndroidUpdate {
    private static final String PREFS = "self-update";

    static File cache(Context context) { return new File(context.getCacheDir(), "self-update"); }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static PackageInstaller installer(Context context) {
        return context.getPackageManager().getPackageInstaller();
    }

    static boolean recover(Context context, long current) {
        File dir = cache(context);
        if (dir.isDirectory()) emptyDirectory(dir);
        SharedPreferences p = prefs(context);
        long expected = p.getLong("target", -1);
        if (expected <= current) p.edit().clear().apply();
        try {
            for (PackageInstaller.SessionInfo s : installer(context).getMySessions()) {
                if (context.getPackageName().equals(s.getAppPackageName()) && !s.isSealed())
                    abandon(context, s.getSessionId());
            }
        } catch (RuntimeException ignored) {}
        return expected == current;
    }

    static void verify(Context context, File apk, JSONObject info) throws Exception {
        PackageManager pm = context.getPackageManager();
        PackageInfo local = pm.getPackageInfo(context.getPackageName(), PackageManager.GET_SIGNING_CERTIFICATES);
        PackageInfo next = pm.getPackageArchiveInfo(apk.getAbsolutePath(), PackageManager.GET_SIGNING_CERTIFICATES);
        require(next != null && local.packageName.equals(next.packageName), 403, "安装包不属于云笺，已停止更新");
        require(next.getLongVersionCode() == info.getLong("versionCode")
                && next.getLongVersionCode() > local.getLongVersionCode()
                && info.getString("versionName").equals(next.versionName), 409, "安装包版本不符，已停止更新");
        require(local.signingInfo != null && next.signingInfo != null, 403, "无法读取安装包签名，已停止更新");
        Signature[] current = local.signingInfo.getApkContentsSigners();
        Signature[] incoming = next.signingInfo.getApkContentsSigners();
        require(current != null && incoming != null && current.length == 1 && incoming.length == 1
                && current[0].equals(incoming[0]), 403, "安装包签名与本机云笺不一致，已停止更新");
    }

    static int stage(Context context, File apk, JSONObject info, TransferControl control) throws Exception {
        long size = info.getLong("bytes");
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(context.getPackageName());
        params.setSize(size);
        if (Build.VERSION.SDK_INT >= 31)
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        if (Build.VERSION.SDK_INT >= 33)
            params.setPackageSource(PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE);
        PackageInstaller installer = installer(context);
        int id = installer.createSession(params);
        boolean written = false;
        try {
            try (PackageInstaller.Session session = installer.openSession(id);
                    InputStream in = new FileInputStream(apk);
                    OutputStream out = session.openWrite("base.apk", 0, size)) {
                ReleaseDownload.copyVerified(in, out, info, control, null);
                session.fsync(out);
            }
            control.check();
            written = true;
            return id;
        } finally {
            if (!written) abandon(context, id);
        }
    }

    static String action(Context context, int id) {
        return context.getPackageName() + ".INSTALL_RESULT." + id;
    }

    static int pending(Context context) { return prefs(context).getInt("session", -1); }

    static void commit(Context context, int id, long target) throws Exception {
        // PackageInstaller supplies status and the optional system consent intent. Android 15+
        // needs a mutable status receiver. Pin both component and action to this session.
        Intent result = new Intent(context, InstallResult.class).setAction(action(context, id));
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
        PendingIntent callback = PendingIntent.getBroadcast(context, id, result, flags);
        try (PackageInstaller.Session session = installer(context).openSession(id)) {
            prefs(context).edit().putInt("session", id).putLong("target", target).apply();
            session.commit(callback.getIntentSender());
        }
    }

    static void abandon(Context context, int id) {
        if (id < 0) return;
        if (id == pending(context)) prefs(context).edit().clear().apply();
        try { installer(context).abandonSession(id); } catch (RuntimeException ignored) {}
    }

    private AndroidUpdate() {}
}
