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
        a.push();
        Device b = new Device("B");
        check(b.text("文档.md").startsWith("first") && !Files.exists(b.files.resolve("notes.txt")), "independent clone");
        b.writeFile("文档.md", "next\n");
        check(b.ops.execute(b.select("diff", "文档.md")).getInt("minus") == 2, "diff tracked file");
        b.commit("文档.md"); b.push();
        check(a.call("check").getInt("behind") == 1, "fetch detects remote change");
        reject(a::pull, 409, "dirty pull");
        a.commit("notes.txt");
        reject(a::push, 409, "non-fast-forward push");
        a.pull();
        check(a.text("文档.md").equals("next\n") && a.text("notes.txt").startsWith("do not"), "clean two-sided merge");
        a.push(); b.pull();
        check(b.text("notes.txt").startsWith("do not"), "fast-forward");
        a.writeFile("文档.md", "change A\n"); a.commit("文档.md");
        JSONObject oldPush = a.req("push");
        b.writeFile("文档.md", "change B\n"); b.commit("文档.md"); b.push();
        reject(() -> a.ops.execute(oldPush), 409, "remote moved after review");
        reject(a::pull, 409, "conflict preflight");
        check(a.text("文档.md").equals("change A\n") && a.call("status").getJSONArray("changes").length()==0, "conflict leaves working tree untouched");
        Files.delete(b.files.resolve("notes.txt"));
        b.commit("notes.txt"); b.push();
        Device c = new Device("C");
        check(!Files.exists(c.files.resolve("notes.txt")), "deleted file submitted");
    }

    public static void main(String[] args) throws Exception {
        Path parent = args.length > 0 ? Paths.get(args[0]) : Paths.get(System.getProperty("java.io.tmpdir"));
        base = Files.createTempDirectory(parent, "yj-test-");
        try {
            GitEnvironment.install(base.resolve("config").toFile());
            localTests();
            gitTests();
            System.out.println("All checks passed: " + count);
        } finally { cleanTemp(base.toFile()); }
    }
}
