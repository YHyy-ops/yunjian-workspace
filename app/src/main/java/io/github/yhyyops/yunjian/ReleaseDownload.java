package io.github.yhyyops.yunjian;

import static io.github.yhyyops.yunjian.Support.*;
import java.io.*;
import java.net.*;
import java.nio.file.Files;
import java.security.MessageDigest;
import javax.net.ssl.HttpsURLConnection;
import org.json.*;

/** Anonymous, size-bounded, streaming APK download. Only native release metadata selects the source. */
final class ReleaseDownload {
    interface Progress { void update(long received, long total); }

    static boolean allowed(URL u, JSONObject info) {
        if (!"https".equals(u.getProtocol()) || u.getUserInfo() != null || u.getPort() != -1
                || u.getRef() != null || !u.getAuthority().equals(u.getHost())) return false;
        String host = u.getHost();
        if (host.equals("github.com")) return u.toString().equals(info.optString("url"));
        if (!info.optBoolean("repositoryDownload"))
            return host.equals("release-assets.githubusercontent.com") || host.equals("objects.githubusercontent.com");
        String prefix = "/" + Hub.APP_REPO + "/";
        String tail = "main/downloads/" + info.optString("apk");
        return host.equals("raw.githubusercontent.com")
                && (u.getPath().equals(prefix + "refs/heads/" + tail) || u.getPath().equals(prefix + tail));
    }

    static File fetch(JSONObject release, long current, File cache, TransferControl control, Progress progress) throws Exception {
        JSONObject info = Hub.updateInfo(release, current);
        require(info.getBoolean("newer"), 409, "当前版本无需更新");
        URL url = new URL(info.getString("url"));
        for (int count = 0; count < 5; count++) {
            control.check();
            require(allowed(url, info), 403, "更新地址不属于云笺的 GitHub 下载源，已停止下载");
            HttpsURLConnection c = (HttpsURLConnection)url.openConnection();
            try {
                control.watch(c);
                c.setInstanceFollowRedirects(false);
                c.setUseCaches(false);
                c.setConnectTimeout(16000);
                c.setReadTimeout(30000);
                c.setRequestProperty("User-Agent", "Yunjian-Workspace/Android");
                c.setRequestProperty("Accept-Encoding", "identity");
                int response = c.getResponseCode();
                if (response == 301 || response == 302 || response == 303 || response == 307 || response == 308) {
                    String next = c.getHeaderField("Location");
                    require(next != null && !next.isEmpty(), 502, "下载地址无效，请稍后重试");
                    url = new URL(url, next);
                    continue;
                }
                require(response == 200, 502, "GitHub 暂时无法提供安装包，请检查网络后重试");
                String encoding = c.getContentEncoding();
                long length = c.getContentLengthLong();
                require((encoding == null || "identity".equalsIgnoreCase(encoding))
                        && (length < 0 || length == info.getLong("bytes")), 409, "安装包大小不符，已停止下载");
                try (InputStream in = c.getInputStream()) {
                    return save(in, info, cache, control, progress);
                }
            } finally { c.disconnect(); }
        }
        throw new Problem(502, "下载地址跳转次数过多，请稍后重试");
    }

    static File save(InputStream in, JSONObject info, File cache, TransferControl control, Progress progress) throws Exception {
        Files.createDirectories(cache.toPath());
        File apk = File.createTempFile("update-", ".apk", cache);
        boolean valid = false;
        try {
            try (FileOutputStream out = new FileOutputStream(apk)) {
                copyVerified(in, out, info, control, progress);
                out.getFD().sync();
            }
            control.check();
            valid = true;
            return apk;
        } finally {
            if (!valid) Files.deleteIfExists(apk.toPath());
        }
    }

    // Check both the downloaded file and the exact bytes sent to PackageInstaller.
    static void copyVerified(InputStream in, OutputStream out, JSONObject info, TransferControl control, Progress progress)
            throws Exception {
        long expected = info.getLong("bytes"), received = 0;
        require(expected > 0 && expected < 128 * 1024 * 1024, 400, "安装包大小无效");
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] buffer = new byte[65536];
        while (true) {
            control.check();
            int n = in.read(buffer);
            if (n == -1) break;
            control.check();
            received += n;
            require(received <= expected, 409, "安装包比预期大，已停止下载");
            digest.update(buffer, 0, n);
            out.write(buffer, 0, n);
            if (progress != null) progress.update(received, expected);
        }
        control.check();
        require(received == expected, 409, "安装包下载不完整，请重试");
        require(hex(digest.digest()).equals(info.getString("sha256")), 409, "安装包校验失败，已停止更新");
    }

    private ReleaseDownload() {}
}
