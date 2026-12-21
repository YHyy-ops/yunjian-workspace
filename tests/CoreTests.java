package io.github.yhyyops.yunjian;

import static io.github.yhyyops.yunjian.Support.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.eclipse.jgit.api.Git;
import org.json.*;

/** Two independent tablets and a bare file remote. No credentials, network access, or existing projects. */
public final class CoreTests {
    private static int count;
    private static Path base;
    private static final String DEST = "sample/notes";
    private static final GitOps.Host HOST = new GitOps.Host() {
        public String origin(String full) { return base.resolve("origin.git").toUri().toString(); }
        public String token() { return ""; }
        public JSONObject author() { return json("name", "Test", "email", "test@example.org"); }
    };

    static void check(boolean v, String why) {
        if (!v) throw new AssertionError(why);
        System.out.println("PASS " + ++count + " " + why);
    }

    interface Action { void run() throws Exception; }
    static void reject(Action action, int status, String why) throws Exception {
        try { action.run(); }
        catch (Problem expected) { check(expected.status == status, why + " " + expected.getMessage()); return; }
        throw new AssertionError("not rejected: " + why);
    }

    static final class Device {
        final LocalFiles files;
        final GitOps ops;
        Device(String name) throws Exception {
            files = new LocalFiles(base.resolve(name));
            Files.createDirectories(files.tree);
            ops = new GitOps(files, json("branch", "main", "fullName", DEST), HOST, null);
            ops.initialize();
        }
        JSONObject call(String action) throws Exception { return ops.execute(json("action", action)); }
        JSONObject request(String action, JSONObject state) throws Exception {
            return json("action", action, "branch", "main", "head", state.getString("head"),
                    "remoteHead", state.getString("remoteHead"), "destination", DEST,
                    "confirmed", true, "create", state.getString("remoteHead").isEmpty());
        }
        JSONObject req(String action) throws Exception { return request(action, call("check")); }
        JSONObject select(String action, String name) throws Exception {
            JSONObject s = call("status");
            JSONArray changes = s.getJSONArray("changes");
            for (int i = 0; i < changes.length(); i++) {
                JSONObject row = changes.getJSONObject(i);
                if (name.equals(row.getString("path"))) {
                    return request(action, s).put("files", new JSONArray().put(row)).put("message", "Test " + name);
                }
            }
            throw new AssertionError("Expected change to " + name + " in " + s);
        }
        void writeFile(String name, String content) throws Exception {
            boolean create = !Files.exists(files.resolve(name));
            JSONObject d = create ? json("path", name) : files.text(name);
            files.save(d.put("text", content), create);
        }
        void commit(String name) throws Exception { ops.execute(select("commit", name)); }
        void push() throws Exception { ops.execute(req("push")); }
        void pull() throws Exception { ops.execute(req("pull").put("merge", true)); }
        String text(String name) throws Exception { return files.text(name).getString("text"); }
    }

    static void startupTests() throws Exception {
        File dir = Files.createDirectory(base.resolve("startup")).toFile();
        StartupGuard first = new StartupGuard(dir);
        check(first.begin(true) == StartupGuard.Mode.SHORTCUT && dir.list().length == 0,
                "shortcut opens directly without marking a WebView start");
        check(first.begin(false) == StartupGuard.Mode.FULL, "first normal launch enters full editor");
        File[] entries = dir.listFiles();
        check(entries.length == 1 && entries[0].length() == 0, "startup marker has no document content");
        StartupGuard next = new StartupGuard(dir);
        check(next.begin(false) == StartupGuard.Mode.RECOVERY, "interrupted startup uses native mode");
        check(next.begin(true) == StartupGuard.Mode.SHORTCUT && next.begin(false) == StartupGuard.Mode.RECOVERY,
                "quick editor does not cancel recovery");
        check(next.clear() && new StartupGuard(dir).begin(false) == StartupGuard.Mode.FULL,
                "explicit retry can start full editor");
        check(next.clear() && next.clear() && new StartupGuard(dir).begin(false) == StartupGuard.Mode.FULL,
                "mounted home clears pending state for next launch");
        check(new StartupGuard(null).begin(false) == StartupGuard.Mode.NO_STORAGE &&
                new StartupGuard(entries[0]).begin(false) == StartupGuard.Mode.NO_STORAGE,
                "unavailable state directory uses native mode");
    }

    static void localTests() throws Exception {
        LocalFiles f = new LocalFiles(base.resolve("files"));
        Files.createDirectories(f.tree);
        for (String name : new String[]{"../a", "/root", "a//b", "a/.git/objects", "b.key", "id_rsa", "x\\.txt", ".env", ".ssh/config", "a\u0000b"})
            reject(() -> f.resolve(name), 400, "reject unsafe path");
        Path secret = base.resolve("secret");
        write(secret, "private".getBytes(UTF8));
        Files.createSymbolicLink(f.tree.resolve("link.md"), secret);
        reject(() -> f.text("link.md"), 400, "symlink blocked");
        String path = "笔记/测试.md";
        write(f.resolve(path), "\ufeff标题\r\n".getBytes(UTF8));
        JSONObject pre = f.text(path);
        check("标题\n".equals(pre.getString("text")), "UTF-8 BOM and newline normalization");
        f.save(pre.put("text", "新版\n"), false);
        check("\ufeff新版\r\n".equals(string(Files.readAllBytes(f.resolve(path)))), "BOM and CRLF preserved");
        reject(() -> f.save(pre, false), 409, "outdated write");
        reject(() -> f.save(pre, true), 409, "create does not replace");
        for (int i = 0; i < 21; i++) f.save(f.text(path).put("text", "#" + i), false);
        JSONArray history = f.history(path, "").getJSONArray("entries");
        check(history.length() == 20, "history limit");
        check("#19".equals(f.history(path, history.getJSONObject(0).getString("id")).getString("text")), "restore previous version");
        check(f.list().length() == 1, "only safe files listed");
        reject(() -> f.save(json("path", "example.png", "text", ""), true), 415, "non-text save");
        f.importFile("程序.py", new ByteArrayInputStream("print(1)".getBytes(UTF8)));
        check("print(1)".equals(f.text("程序.py").getString("text")), "local import");
        byte[] sample = "%PDF-1.7".getBytes(UTF8);
        f.importFile("report.pdf", new ByteArrayInputStream(sample));
        check(Arrays.equals(sample, Files.readAllBytes(f.existing("report.pdf"))), "streaming import");
        reject(() -> f.importFile("report.pdf", new ByteArrayInputStream(new byte[0])), 409, "duplicate import rejected");
    }

    static void gitTests() throws Exception {
        try (Git bare = Git.init().setBare(true).setInitialBranch("main").setDirectory(base.resolve("origin.git").toFile()).call()) {
            check(bare.getRepository().isBare(), "isolated bare remote");
        }
        Device a = new Device("A");
        check(a.call("check").getString("head").isEmpty(), "empty remote");
        a.writeFile("文档.md", "first\n");
        a.writeFile("notes.txt", "do not push yet\n");
        JSONObject stale = a.select("commit", "文档.md");
        a.writeFile("文档.md", "first\nsecond\n");
        reject(() -> a.ops.execute(stale), 409, "stale selection blocked");
        check(a.ops.execute(a.select("diff", "文档.md")).getInt("plus") == 2, "diff new file");
        a.commit("文档.md");
        check(a.call("status").getJSONArray("changes").length() == 1, "only selected file committed");
        JSONObject invalid = a.req("push").put("confirmed", false);
        reject(() -> a.ops.execute(invalid), 400, "unconfirmed push");
        check(a.ops.execute(a.req("review").put("direction", "push")).getInt("total") == 1, "review first push");
        GitReview local = new GitReview(a.call("status"));
        check(!local.canPull() && !local.canPush() && local.selectable.length() == 1, "offline first native status");
        reject(() -> local.confirm(true), 409, "native push without check");
        GitReview first = new GitReview(a.call("check"));
        check(first.canPush() && !first.canPull() && first.summary().contains("首次推送"), "native new branch status");
        String firstPlan = first.preview(true, a.ops.execute(first.review(true)));
        check(firstPlan.contains(DEST) && firstPlan.contains("文档.md") && !firstPlan.contains("notes.txt"), "native review excludes uncommitted files");
        check(first.confirm(true).getBoolean("create") && first.confirm(true).getString("destination").equals(DEST), "native confirmed destination");
        a.ops.execute(first.confirm(true));
        Device b = new Device("B");
        check(b.text("文档.md").startsWith("first") && !Files.exists(b.files.resolve("notes.txt")), "independent clone");
        b.writeFile("文档.md", "next\n");
        check(b.ops.execute(b.select("diff", "文档.md")).getInt("minus") == 2, "diff tracked file");
        b.commit("文档.md"); b.push();
        check(a.call("check").getInt("behind") == 1, "fetch detects remote change");
        GitReview dirty = new GitReview(a.call("check"));
        check(!dirty.canPull() && !dirty.canPush() && dirty.summary().contains("请先处理本地改动"), "native dirty pull disabled");
        reject(() -> dirty.review(false), 409, "native uncommitted pull review");
        reject(a::pull, 409, "dirty pull");
        a.commit("notes.txt");
        reject(a::push, 409, "non-fast-forward push");
        GitReview both = new GitReview(a.call("check"));
        check(both.canPull() && !both.canPush() && both.diverged(), "native split history");
        check(both.preview(false, a.ops.execute(both.review(false))).contains("合并") && both.confirm(false).getBoolean("merge"),
            "native split history requires merge review");
        a.ops.execute(both.confirm(false));
        check(a.text("文档.md").equals("next\n") && a.text("notes.txt").startsWith("do not"), "clean two-sided merge");
        GitReview ready = new GitReview(a.call("check"));
        check(ready.canPush() && !ready.confirm(true).getBoolean("create"), "native update existing branch");
        a.ops.execute(ready.confirm(true));
        GitReview ff = new GitReview(b.call("check"));
        check(ff.canPull() && !ff.confirm(false).getBoolean("merge"), "native fast-forward confirmation");
        b.ops.execute(ff.confirm(false));
        check(b.text("notes.txt").startsWith("do not"), "fast-forward");
        GitReview done = new GitReview(b.call("check"));
        check(!done.canPull() && !done.canPush() && done.summary().contains("与 GitHub 一致"), "native synchronized state");
        JSONObject gone = b.call("check").put("remoteMissing", true).put("ahead", 1);
        GitReview removed = new GitReview(gone);
        check(!removed.canPush() && removed.summary().contains("已被移除"), "native deleted branch blocked");
        a.writeFile("文档.md", "change A\n"); a.commit("文档.md");
        JSONObject oldPush = new GitReview(a.call("check")).confirm(true);
        b.writeFile("文档.md", "change B\n"); b.commit("文档.md"); b.push();
        reject(() -> a.ops.execute(oldPush), 409, "remote moved after review");
        reject(a::pull, 409, "conflict preflight");
        check(a.text("文档.md").equals("change A\n") && a.call("status").getJSONArray("changes").length()==0, "conflict leaves working tree untouched");
        Files.delete(b.files.resolve("notes.txt"));
        b.commit("notes.txt"); b.push();
        Device c = new Device("C");
        check(!Files.exists(c.files.resolve("notes.txt")), "deleted file submitted");
        streamingTests(b, c);
    }

    /** Exercise the actual packed-object stream, including Android's inflater close order. */
    static void streamingTests(Device writer, Device reader) throws Exception {
        String path = "资料/多页附件.pdf";
        byte[] bytes = new byte[3 * 1024 * 1024 + 37];
        for (int i = 0; i < bytes.length; i++) bytes[i] = (byte)(i * 73);
        write(writer.files.resolve(path), bytes);
        writer.commit(path);
        writer.push();
        reader.pull();
        check(Arrays.equals(bytes, Files.readAllBytes(reader.files.existing(path))), "large file fast-forward pull");
        Hub offline = new Hub(null) {
            @Override public String origin(String full) {
                if (!DEST.equals(full)) throw new AssertionError("unexpected test remote");
                return HOST.origin(full);
            }
            @Override public String token() { return ""; }
            @Override public JSONObject author() { return HOST.author(); }
            @Override JSONObject inspect(String full) {
                return json("fullName", full, "name", "notes", "branch", "main", "size", 4096);
            }
        };
        Workbench app = new Workbench(base.resolve("streaming").toFile(), offline, "test", 1);
        try {
            JSONObject job = app.request("import", json(), json("fullName", DEST));
            long start = System.nanoTime();
            while (job.getString("state").equals("pending")) {
                if (System.nanoTime() - start > 180_000_000_000L) throw new AssertionError("clone timed out");
                Thread.sleep(50);
                job = app.request("import", json("job", job.getString("job")), json());
            }
            check(job.getString("state").equals("ready"), "full import past 2 MiB threshold " + job.optString("message"));
            String id = job.getString("id");
            check(Arrays.equals(bytes, Files.readAllBytes(app.files(id).existing(path))), "large clone matches every byte");
            JSONObject status = app.request("git", json("repo", id), json("action", "status")).getJSONObject("result");
            check(status.getJSONArray("changes").length() == 0 && status.getString("head").equals(writer.call("status").getString("head")),
                    "large clone publishes a clean Git worktree");
        } finally { app.stop(); }
    }

    static void errorTests() {
        String unknown = safeError(new IOException("/private/path/demo-credential"));
        check(!unknown.contains("空间") && !unknown.contains("private") && !unknown.contains("credential"),
                "unclassified errors neither imply low space nor expose private values");
        check(safeError(new IOException("nested", new NullPointerException("Inflater has been closed"))).contains("解压器"),
                "closed inflater gets an actionable diagnosis");
        check(safeError(new IOException("write failed: ENOSPC (No space left on device)")).contains("空间不足"),
                "real disk exhaustion retains a distinct warning");
        check(safeError(new FileSystemException("test", null, "File name too long")).contains("路径"),
                "overlong path recognized separately");
    }

    static void applicationTests() throws Exception {
        Hub host = new Hub(new Hub.Session() {
            public String secret() { return ""; }
            public JSONObject identity() { return json("login", ""); }
            public void connect(JSONObject user, String value) { throw new UnsupportedOperationException(); }
            public void signOut() {}
        });
        reject(() -> host.origin("example/../other"), 400, "reject remote traversal");
        reject(() -> host.origin("https://github.com/owner/repo"), 400, "no arbitrary remote URLs");
        reject(() -> host.origin("user@host/repo"), 400, "no embedded credentials");
        check(host.origin("sample/my.git.repo").equals("https://github.com/sample/my.git.repo.git"), "fixed remote host");
        JSONObject stable = json("versionName", "1.2.0", "versionCode", 10200, "bytes", 10000,
            "apk", "Yunjian-Workspace-1.2.0.apk", "sha256", sha(new byte[0]), "url", "https://example.org");
        check(!Hub.updateInfo(stable, 10200).getBoolean("newer") && !Hub.updateInfo(stable, 10300).getBoolean("newer"),
                "equal or older versions ignored");
        JSONObject fresh = Hub.updateInfo(stable, 10000);
        check(fresh.getBoolean("newer") && fresh.getString("url").equals(Hub.REPO_URL
                + "/releases/download/v1.2.0/Yunjian-Workspace-1.2.0.apk"), "update links pinned to project");
        JSONObject fromRepo = Hub.updateInfo(stable.put("repositoryDownload", true), 10000);
        check(fromRepo.getString("url").equals(Hub.REPO_URL
                + "/raw/refs/heads/main/downloads/Yunjian-Workspace-1.2.0.apk"), "repository update pinned to downloads");
        check(fromRepo.getBoolean("newer") && fromRepo.getLong("bytes") == 10000 &&
                fromRepo.getString("sha256").equals(stable.getString("sha256")), "repository update preserves integrity fields");
        reject(() -> Hub.updateInfo(stable.put("bytes", 0), 10000), 400, "empty update rejected");
        reject(() -> Hub.updateInfo(stable.put("bytes", 128 * 1024 * 1024), 10000), 400, "oversize update rejected");
        stable.put("bytes", 10000);
        reject(() -> Hub.updateInfo(stable.put("apk", "../unknown.apk"), 10000), 400, "invalid update filename");
        reject(() -> Hub.updateInfo(stable.put("apk", "Yunjian-Workspace-1.2.0.apk").put("sha256", "bad"), 10000),
                400, "malformed update checksum");
        File storage = base.resolve("app").toFile();
        Workbench desk = new Workbench(storage, host, "0.9.0", 9000);
        JSONObject p = desk.request("newLocal", json(), json("name", "新仓库"));
        JSONObject q = json("repo", p.getString("id"), "path", "README.md");
        reject(() -> desk.request("newLocal", json(), json("name", "新仓库")), 409, "duplicate local name blocked");
        reject(() -> desk.request("list", json("repo", "../"), json()), 400, "project traversal blocked");
        JSONObject file = desk.request("text", q, json());
        desk.request("save", q, file.put("text", "unsynced tablet changes"));
        check(desk.request("git", q, json("action", "status")).getJSONObject("result")
                 .getJSONArray("changes").length() == 1, "local Git initializes on demand");
        desk.stop();
        Workbench upgraded = new Workbench(storage, host, "1.0.0", 10000);
        check(upgraded.request("text", q, json()).getString("text").equals("unsynced tablet changes"), "upgrade keeps unsynced edits");
        check(upgraded.request("history", q, json()).getJSONArray("entries").length() == 1, "upgrade keeps snapshots");
        JSONObject catalog = upgraded.request("repositories", json(), json());
        check(catalog.getString("version").equals("1.0.0") && catalog.getJSONArray("repositories").length() == 2, "upgrade keeps projects");
        upgraded.stop();
    }

    public static void main(String[] args) throws Exception {
        Path parent = args.length > 0 ? Paths.get(args[0]) : Paths.get(System.getProperty("java.io.tmpdir"));
        base = Files.createTempDirectory(parent, "yj-test-");
        try {
            GitEnvironment.install(base.resolve("config").toFile());
            errorTests();
            startupTests();
            localTests();
            gitTests();
            applicationTests();
            System.out.println("All checks passed: " + count);
        } finally { cleanTemp(base.toFile()); }
    }
}
