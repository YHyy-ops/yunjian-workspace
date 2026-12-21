package io.github.yhyyops.yunjian;

import static io.github.yhyyops.yunjian.Support.*;
import java.net.URI;
import java.nio.file.*;
import org.json.JSONObject;

/** Optional, explicitly requested online test. Only reads this project's public GitHub repository. */
public final class GitHubReadTest {
    private static void cancelPublicClone(Path root, Hub hub) throws Exception {
        Workbench app = new Workbench(root.toFile(), hub, "read-only test", 1);
        try {
            JSONObject r = app.request("import", json(), json("fullName", Hub.APP_REPO));
            JSONObject key = json("job", r.getString("job"));
            long start = System.nanoTime();
            while (r.getString("state").equals("pending") && (!r.getString("stage").contains("下载对象")
                    || r.getInt("completed") < 1)) {
                require(System.nanoTime() - start < 120_000_000_000L, 500, "timed out before transfer");
                Thread.sleep(5);
                r = app.request("import", key, json());
            }
            require("pending".equals(r.getString("state")), 500, "transfer did not reach cancellable object download");
            long stop = System.nanoTime();
            r = app.request("cancelImport", key, json());
            while (r.getString("state").equals("cancelling")) {
                require(System.nanoTime() - stop < 45_000_000_000L, 500, "cancel timed out");
                Thread.sleep(10);
                r = app.request("import", key, json());
            }
            require("cancelled".equals(r.getString("state")) && app.staging.toFile().list().length == 0
                    && !Files.exists(app.projects.resolve(r.getString("id"))), 500, "incomplete cancellation cleanup");
            System.out.println("Verified live clone cancellation and empty staging, " +
                    (System.nanoTime() - stop) / 1_000_000 + " ms");
        } finally { app.stop(); }
    }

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
            TransferControl transfer = new TransferControl();
            GitOps ops = new GitOps(files, project, hub, null, transfer);
            transfer.start();
            try { ops.initialize(); } finally { transfer.finish(); }
            require(files.text("README.md").getString("text").contains("云笺 Workspace"), 500, "README mismatch");
            JSONObject s = ops.execute(json("action", "check"));
            require(s.getInt("ahead") == 0 && s.getInt("behind") == 0 && s.getJSONArray("changes").length() == 0
                    && s.getInt("hidden") == 0 && s.getString("remoteHead").equals(s.getString("head")), 500, "clone mismatch");
            System.out.println("Verified HTTPS clone, fetch and clean status at " + s.getString("head"));
            if (args.length != 0 && args[0].equals("--check-update")) {
                cancelPublicClone(root.resolve("transfer"), hub);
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
                long[] last = {0};
                TransferControl control = new TransferControl();
                control.start();
                try {
                    Path apk = ReleaseDownload.fetch(update, 0, root.resolve("cache").toFile(), control, (now, total) -> {
                        require(now >= last[0] && now <= total, 500, "progress out of range");
                        last[0] = now;
                    }).toPath();
                    require(last[0] == update.getLong("bytes") && Files.size(apk) == last[0], 500, "partial update");
                    System.out.println("Verified anonymous in-app APK download and digest, " + last[0] + " bytes");
                } finally { control.finish(); }
            }
        } finally { cleanTemp(root.toFile()); }
    }
}
