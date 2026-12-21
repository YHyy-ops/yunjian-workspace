package io.github.yhyyops.yunjian;

import static io.github.yhyyops.yunjian.Support.*;
import java.net.URI;
import java.nio.file.*;
import org.json.JSONObject;

/** Optional, explicitly requested online test. Only reads this project's public GitHub repository. */
public final class GitHubReadTest {
    public static void main(String[] args) throws Exception {
        String proxy = System.getenv("HTTPS_PROXY");
        if (proxy != null && !proxy.isEmpty()) {
            URI uri = URI.create(proxy);
            System.setProperty("https.proxyHost", uri.getHost());
            System.setProperty("https.proxyPort", String.valueOf(uri.getPort()));
        }
        Hub hub = new Hub(new Hub.Session() {
            public String secret() { return ""; }
            public JSONObject identity() { return json("login", ""); }
            public void connect(JSONObject user, String token) { throw new UnsupportedOperationException(); }
            public void signOut() {}
        });
        Path root = Files.createTempDirectory("yj-readonly-");
        try {
            GitEnvironment.install(root.resolve("config").toFile());
            JSONObject project = hub.inspect(Hub.APP_REPO);
            require(project.getString("visibility").equals("public"), 400, "repository must be public");
            System.out.println("Public API metadata passed");
            LocalFiles files = new LocalFiles(root.resolve("checkout"));
            GitOps ops = new GitOps(files, project, hub, null);
            ops.initialize();
            require(files.text("README.md").getString("text").contains("云笺 Workspace"), 500, "README mismatch");
            JSONObject s = ops.execute(json("action", "check"));
            require(s.getInt("ahead") == 0 && s.getInt("behind") == 0 && s.getJSONArray("changes").length() == 0
                    && s.getInt("hidden") == 0 && s.getString("remoteHead").equals(s.getString("head")), 500, "clone mismatch");
            System.out.println("Verified HTTPS clone, fetch and clean status at " + s.getString("head"));
            if (args.length != 0 && args[0].equals("--check-update")) {
                JSONObject update = hub.update(0);
                require(update.getBoolean("newer"), 500, "old version must see an update");
                require(!hub.update(update.getLong("versionCode")).getBoolean("newer"), 500, "current version");
                JSONObject copy = new JSONObject(files.text("updates/stable.json").getString("text"));
                require(copy.getString("sha256").equals(update.getString("sha256"))
                        && copy.getString("versionName").equals(update.getString("versionName"))
                        && copy.getLong("versionCode") == update.getLong("versionCode"), 500, "API and Git disagree");
                if (copy.optBoolean("repositoryDownload")) {
                    String file = "downloads/" + update.getString("apk");
                    Path apk = files.existing(file);
                    require(Files.size(apk) == update.getLong("bytes")
                            && sha(Files.readAllBytes(apk)).equals(update.getString("sha256"))
                            && update.getString("url").equals(Hub.REPO_URL + "/raw/refs/heads/main/" + file),
                            500, "repository APK does not match published update");
                }
                System.out.println("Update metadata passed: " + update.getString("url"));
            }
        } finally { cleanTemp(root.toFile()); }
    }
}
