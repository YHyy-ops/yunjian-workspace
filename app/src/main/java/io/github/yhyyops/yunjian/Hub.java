package io.github.yhyyops.yunjian;

import static io.github.yhyyops.yunjian.Support.*;

import java.io.*;
import java.net.*;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;
import org.json.*;

/** Only the native client can authenticate, and only to GitHub. Never return secrets to the UI. */
class Hub implements GitOps.Host {
    static final String APP_REPO = "YHyy-ops/yunjian-workspace";
    static final String REPO_URL = "https://github.com/" + APP_REPO;
    static final String LATEST = REPO_URL + "/releases/latest";
    static final String TOKEN_PAGE = "https://github.com/settings/personal-access-tokens/new?name=Yunjian%20Workspace&contents=write&metadata=read";
    interface Session {
        String secret() throws Exception;
        JSONObject identity();
        void connect(JSONObject account, String token) throws Exception;
        void signOut() throws Exception;
    }

    final Session session;
    Hub(Session session) { this.session = session; }
    @Override public String token() throws Exception { return session.secret(); }
    @Override public JSONObject author() {
        JSONObject user = session.identity();
        if (!user.optString("login").isEmpty()) {
            String login = user.optString("login");
            return json("name", login, "email", user.optLong("id") + "+" + login + "@users.noreply.github.com");
        }
        return json("name", "Yunjian", "email", "local@tablet.invalid");
    }

    @Override public String origin(String fullName) {
        require(fullName.matches("[a-zA-Z0-9][a-zA-Z0-9-]{0,38}/[a-zA-Z0-9_.-]{1,100}")
            && !fullName.endsWith("/.") && !fullName.endsWith("/.."), 400, "GitHub 仓库地址无效");
        return "https://github.com/" + fullName + ".git";
    }

    private static String get(String path, String token, boolean raw) throws Exception {
        return get(path, token, raw, null);
    }

    private static String get(String path, String token, boolean raw, TransferControl transfer) throws Exception {
        HttpsURLConnection c = (HttpsURLConnection) new URL("https://api.github.com" + path).openConnection();
        c.setConnectTimeout(16000);
        c.setReadTimeout(30000);
        c.setUseCaches(false);
        c.setInstanceFollowRedirects(false);
        c.setRequestProperty("Accept", raw ? "application/vnd.github.raw+json" : "application/vnd.github+json");
        c.setRequestProperty("User-Agent", "Yunjian-Workspace/Android");
        if (token != null && !token.isEmpty()) c.setRequestProperty("Authorization", "Bearer " + token);
        try {
            if (transfer != null) transfer.watch(c);
            int code = c.getResponseCode();
            if (code == 401) throw new Problem(code, "GitHub 令牌无效或已过期，请重新连接账号");
            if (code == 404) throw new Problem(code, "未找到仓库或内容，请检查地址和访问权限");
            if (code == 403 || code == 429) throw new Problem(code, "GitHub 请求受限，请核对当前授权或稍后重试");
            if (code == 301 || code == 302) throw new Problem(409, "仓库地址已更改，请使用新的地址");
            require(code == 200, code, "GitHub 暂时无法完成请求，请稍后重试");
            return string(bytes(c.getInputStream(), raw ? 32768 : 6 * 1024 * 1024));
        } finally { c.disconnect(); }
    }

    void connect(String value) throws Exception {
        require(value != null && value.matches("(github_pat_|ghp_)[A-Za-z0-9_]{20,250}"), 400,
                "请输入 GitHub 个人访问令牌，请勿输入账号密码");
        JSONObject user = new JSONObject(get("/user", value, false));
        session.connect(json("login", user.getString("login"), "id", user.getLong("id")), value);
    }

    JSONObject format(JSONObject repo) throws Exception {
        String full = repo.getString("full_name");
        origin(full);
        return json("fullName", full, "name", full.substring(full.indexOf('/') + 1), "owner", full.substring(0, full.indexOf('/')),
            "visibility", repo.optBoolean("private") ? "private" : "public", "branch", repo.optString("default_branch", "main"),
            "size", repo.optLong("size", 0), "local", false);
    }

    JSONObject inspect(String name) throws Exception { return inspect(name, null); }

    JSONObject inspect(String name, TransferControl transfer) throws Exception {
        origin(name);
        return format(new JSONObject(get("/repos/" + name, token(), false, transfer)));
    }

    JSONArray catalog() throws Exception {
        String key = token();
        JSONArray list = new JSONArray();
        if (key == null || key.isEmpty()) return list;
        for (int page = 1; page <= 10; page++) {
            JSONArray data = new JSONArray(get("/user/repos?per_page=100&sort=pushed&page=" + page, key, false));
            for (int i = 0; i < data.length(); i++) list.put(format(data.getJSONObject(i)));
            if (data.length() < 100) break;
        }
        return list;
    }

    static JSONObject updateInfo(JSONObject stable, long code) throws Exception {
        int next = stable.getInt("versionCode");
        String name = stable.getString("versionName");
        String asset = stable.getString("apk");
        String sha = stable.getString("sha256");
        long length = stable.getLong("bytes");
        require(name.matches("[0-9]{1,4}\\.[0-9]{1,4}\\.[0-9]{1,4}") && next > 0
                && asset.equals("Yunjian-Workspace-" + name + ".apk") && sha.matches("[0-9a-f]{64}")
                && length > 0 && length < 128 * 1024 * 1024, 400, "版本信息格式不正确，请到 GitHub 查看发布记录");
        String path = stable.optBoolean("repositoryDownload")
            ? REPO_URL + "/raw/refs/heads/main/downloads/" + asset
            : REPO_URL + "/releases/download/v" + name + "/" + asset;
        return json("newer", next > code, "versionName", name, "versionCode", next, "sha256", sha,
            "url", path, "bytes", length, "apk", asset, "repositoryDownload", stable.optBoolean("repositoryDownload"));
    }

    JSONObject update(long currentCode) throws Exception {
        // Update checks are anonymous, regardless of which account is connected.
        String path = "/repos/" + APP_REPO + "/contents/updates/stable.json?ref=main";
        return updateInfo(new JSONObject(get(path, null, true)), currentCode);
    }
}
