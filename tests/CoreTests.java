package io.github.yhyyops.yunjian;

import static io.github.yhyyops.yunjian.Support.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import org.eclipse.jgit.api.Git;
import org.json.*;

/** Two independent tablets and a bare file remote. No credentials, network access, or existing projects. */
public final class CoreTests {
    private static int count;
    static Path base;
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

    static void wordTests() throws Exception {
        LegacyWordTests.run();
        DocxReaderTests.run();
        Workbench desk = new Workbench(base.resolve("word").toFile(), new Hub(null), "1.0.5", 10005);
        try {
            String repo = id("local:随手记");
            LocalFiles files = desk.files(repo);
            for (String type : Arrays.asList("doc", "docx")) {
                byte[] bytes = type.equals("doc") ? LegacyWordTests.sample() : DocxReaderTests.sample();
                String path = "Word 中文测试." + type.toUpperCase(Locale.ROOT);
                JSONObject imported = desk.importFile(repo, path, new ByteArrayInputStream(bytes));
                check(imported.getString("kind").equals("word") && !imported.getBoolean("writable"),
                        "read-only Word import " + type);
                JSONObject q = json("repo",repo,"path",path);
                JSONObject book = desk.request("word", q, json());
                check(book.getString("format").equals(type) && book.getJSONArray("blocks").length() > 0,
                        "preview Word from repository " + type);
                reject(() -> desk.request("text", q, json()),415,"Word cannot open as code");
                reject(() -> desk.request("save", q,json("path",path,"text","")),415,"reject Word overwrite");
                reject(() -> desk.importFile(repo, path, new ByteArrayInputStream(bytes)),409,"Word name collision");
                check(Arrays.equals(Files.readAllBytes(files.existing(path)),bytes)
                        && files.history(path,"").getJSONArray("entries").length() == 0,
                        "preview leaves Word bytes and history untouched");
            }
            reject(() -> files.word("README.md"),415,"Word path extension guard");
            reject(() -> files.word("../wrong.docx"),400,"Word traversal guard");
            Path other = files.tree.resolve("link.doc");
            Files.createSymbolicLink(other,files.existing("README.md"));
            reject(() -> files.word("link.doc"),400,"Word link guard");
            write(files.resolve("empty.docx"), new byte[0]);
            reject(() -> files.word("empty.docx"),415,"Word empty file");
            write(files.resolve("lfs.docx"), ("version https://git-lfs.github.com/spec/v1\noid sha256:"+
                    sha(new byte[0])+"\nsize 300\n").getBytes(UTF8));
            reject(() -> files.word("lfs.docx"),415,"Word LFS pointer");
            write(files.resolve("renamed.doc"), DocxReaderTests.sample());
            check("docx".equals(files.word("renamed.doc").optString("format")),"Word extension mismatch");
            try (RandomAccessFile huge = new RandomAccessFile(files.resolve("huge.docx").toFile(), "rw")) {
                huge.setLength(LocalFiles.IMPORT_LIMIT+1L);
            }
            reject(() -> files.word("huge.docx"),413,"Word preview has a size limit");
        } finally { desk.stop(); }
    }

    static void gitTests() throws Exception {
        try (Git bare = Git.init().setBare(true).setInitialBranch("main").setDirectory(base.resolve("origin.git").toFile()).call()) {
            check(bare.getRepository().isBare(), "isolated bare remote");
        }
        partialTests(new Device("partial"));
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

    /** Check exact content, index preservation and read-only historical comparisons. */
    static void partialTests(Device d) throws Exception {
        String name = "章节/小路.md";
        Files.createDirectories(d.files.resolve("章节"));
        String original = "\ufeff原文\r\n中段\r\n末尾";
        String edited = "\ufeff新文\r\n中段\r\n结尾\r\n";
        Files.write(d.files.resolve(name), original.getBytes(UTF8));
        d.commit(name);
        String first = d.call("status").getString("head");
        Files.write(d.files.resolve(name), edited.getBytes(UTF8));
        d.writeFile("另一项.txt", "一起提交\n");
        d.writeFile("保留.txt", "应留在暂存区\n");
        try (Git git = Git.open(d.files.tree.toFile())) {
            git.add().addFilepattern("保留.txt").call();
            JSONObject diff = d.ops.execute(d.select("diff", name));
            check(diff.getBoolean("partial") && diff.getJSONArray("hunks").length() == 2,
                    "separate edits can be selected independently");
            check(d.ops.badges().getString(name).equals("M"), "read-only local change badge");
            JSONObject request = d.select("commit", name);
            JSONArray files = request.getJSONArray("files");
            JSONObject row = files.getJSONObject(0);
            row.put("hunks", new JSONArray());
            reject(() -> d.ops.execute(request), 400, "empty hunk selection");
            row.put("hunks", new JSONArray().put(100));
            reject(() -> d.ops.execute(request), 400, "unknown hunk");
            row.put("hunks", new JSONArray().put(0.25));
            reject(() -> d.ops.execute(request), 400, "non-integer hunk");
            row.put("hunks", new JSONArray().put(0));
            Path attributes = d.files.tree.resolve(".gitattributes");
            Files.write(attributes, "*.md filter=lfs\n".getBytes(UTF8));
            check(!d.ops.execute(d.select("diff", name)).getBoolean("partial"), "no raw hunks for a filtered file");
            reject(() -> d.ops.execute(request), 409, "filter added during review");
            Files.write(attributes, "*.md text eol=lf\n".getBytes(UTF8));
            check(!d.ops.execute(d.select("diff", name)).getBoolean("partial"), "no raw hunks with normalization");
            Files.delete(attributes);
            Files.write(d.files.resolve(name), "changed during review".getBytes(UTF8));
            reject(() -> d.ops.execute(request), 409, "partial commit rejected if the file changed");
            Files.write(d.files.resolve(name), edited.getBytes(UTF8));
            files.put(d.select("commit", "另一项.txt").getJSONArray("files").getJSONObject(0));
            String second = d.ops.execute(request).getString("commit");
            org.eclipse.jgit.lib.Repository repo = git.getRepository();
            check(string(GitPatch.blob(repo, repo.resolve("HEAD"), name)).equals("\ufeff新文\r\n中段\r\n末尾"),
                    "partial commit preserves BOM, CRLF and missing final newline");
            check(string(Files.readAllBytes(d.files.resolve(name))).equals(edited),
                    "partial commit never changes working copy bytes");
            check(git.status().call().getModified().contains(name), "skipped hunk remains unstaged");
            check(git.status().call().getAdded().contains("保留.txt") &&
                    GitPatch.blob(repo, repo.resolve("HEAD"), "保留.txt").length == 0,
                    "unrelated staged file not included");
            check(string(GitPatch.blob(repo, repo.resolve("HEAD"), "另一项.txt")).equals("一起提交\n"),
                    "whole file included in mixed partial commit");
            check(!d.ops.execute(d.select("diff", name)).getBoolean("partial"),
                    "one remaining edit uses whole-file selection");
            reject(() -> d.ops.execute(request), 409, "partial commit cannot replay at another HEAD");
            JSONObject log = d.request("history", d.call("status"));
            check(d.ops.execute(log).getJSONArray("entries").length() == 2, "local commit log");
            check(d.ops.execute(log.put("hash", first)).getInt("total") == 1, "root commit compared with empty tree");
            check(d.ops.execute(log.put("hash", second)).getInt("total") == 2, "first parent change summary");
            JSONObject detail = d.ops.execute(log.put("path", name));
            check(!detail.getBoolean("partial") && detail.getInt("plus") == 1 && detail.getInt("minus") == 1,
                    "read-only history compares committed blobs only");
            reject(() -> d.ops.execute(log.put("path", "保留.txt")), 404, "history refuses unrelated path");
            reject(() -> d.ops.execute(log.put("path", "../.git/config")), 404, "history refuses hidden paths");
            reject(() -> d.ops.execute(log.put("hash", "HEAD~1")), 404, "history accepts only verified commit ids");
        }
        GitPatch insert = GitPatch.compare("one\ntwo\nthree\n".getBytes(UTF8),
                "zero\none\ntwo\n".getBytes(UTF8), true);
        check(string(insert.selected(new JSONArray().put(0))).equals("zero\none\ntwo\nthree\n"),
                "insertion retained without deletion");
        check(string(insert.selected(new JSONArray().put(1))).equals("one\ntwo\n"),
                "deletion retained without insertion");
        GitPatch triple = GitPatch.compare("1\n-\n2\n-\n3\n".getBytes(UTF8),
                "4\n-\n5\n-\n6\n".getBytes(UTF8), true);
        reject(() -> triple.selected(new JSONArray().put(0).put(0)), 400, "duplicate hunk rejected");
        check(GitPatch.describe(GitPatch.compare(new byte[]{0}, new byte[]{1},true)).has("notice"),
                "binary preview blocked");
        check(GitPatch.describe(GitPatch.compare(new byte[]{(byte)0xfe}, new byte[]{1},true)).has("notice"),
                "invalid UTF-8 preview blocked");
        StringBuilder large = new StringBuilder();
        for (int i = 0; i < 530; i++) large.append(i).append('\n');
        GitPatch clipped = GitPatch.compare("x\n-\n2\n".getBytes(UTF8), ("y\n-\n" + large).getBytes(UTF8),true);
        check(GitPatch.describe(clipped).getBoolean("truncated"), "large textual diff clipped");
        reject(() -> clipped.selected(new JSONArray().put(0)), 409, "cannot select blind edits from truncated diff");
        check(d.files.excerpts(new JSONArray().put(name).put("../hidden.md").put("保留.txt")).length()==1,
                "directory samples only visible Markdown");
        JSONArray huge = new JSONArray();
        for(int i = 0; i < 25; i++) huge.put(name);
        reject(() -> d.files.excerpts(huge), 400, "directory samples bounded");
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
            @Override JSONObject inspect(String full, TransferControl transfer) {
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
            JSONObject q = json("repo", id);
            check(app.request("cancelImport", json("job", job.getString("job")), json()).getString("state").equals("ready"),
                    "late cancellation preserves published copy");
            JSONObject preview = app.request("reviewRemoval", q, json());
            check(!preview.getBoolean("risk"), "no unsynced changes at clone");
            check(preview.getLong("bytes") > bytes.length, "removal preview includes worktree and Git storage");
            JSONObject old = removal(preview);
            app.request("create", q, json("path", "work.md", "text", "unsynced"));
            reject(() -> app.request("removeLocal", q, old), 409, "edit invalidates removal consent");
            preview = app.request("reviewRemoval", q, json());
            check(preview.getBoolean("risk") && preview.getInt("changes") == 1, "untracked changes reported offline");
            JSONObject unconfirmed = removal(preview).put("discard", false);
            reject(() -> app.request("removeLocal", q, unconfirmed), 400, "unconfirmed loss of unsaved work blocked");
            JSONObject now = app.request("git", q, json("action", "status")).getJSONObject("result");
            app.request("git", q, json("action", "commit", "branch", "main", "head", now.getString("head"),
                    "files", now.getJSONArray("changes"), "message", "local only"));
            preview = app.request("reviewRemoval", q, json());
            check(preview.getInt("ahead") == 1 && preview.getInt("changes") == 0, "local-only commit reported without fetch");
            Path keep = app.root.resolve("keep-me.txt");
            write(keep, "device".getBytes(UTF8));
            Files.createSymbolicLink(app.files(id).tree.resolve("outside"), keep);
            check(app.request("removeLocal", q, removal(preview)).getBoolean("clean")
                    && !Files.exists(app.projects.resolve(id)) && Files.isRegularFile(keep)
                    && Files.isDirectory(app.projects.resolve(id("local:随手记"))), "remove entire tree without following symlinks");
            reject(() -> app.request("list", q, json()), 404, "removed project unavailable");
            JSONObject retry = awaitImport(app, app.request("import", json(), json("fullName", DEST)));
            check(retry.optString("state").equals("ready") && !Files.exists(app.files(id).tree.resolve("work.md"))
                    && Files.exists(app.files(id).tree.resolve(path)), "same repository can be cloned again, remote unchanged");
        } finally { app.stop(); }
    }

    static JSONObject removal(JSONObject review) throws Exception {
        return json("token", review.getString("token"), "fullName", review.getString("fullName"),
                "confirmed", true, "discard", true);
    }

    static JSONObject awaitImport(Workbench desk, JSONObject job) throws Exception {
        long started = System.nanoTime();
        while (job.getString("state").matches("pending|cancelling")) {
            if (System.nanoTime() - started > 180_000_000_000L) throw new AssertionError("import timeout");
            Thread.sleep(20);
            job = desk.request("import", json("job", job.getString("job")), json());
        }
        return job;
    }

    static void cancellationTests() throws Exception {
        // Stop at metadata lookup, after creating .git, and just before checkout of the packed PDF.
        for (int stage = 0; stage <= 2; stage++) {
            int at = stage;
            CountDownLatch reached = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);
            Hub isolated = new Hub(null) {
                int calls;
                private void pause(int n) {
                    if (n != at) return;
                    reached.countDown();
                    try { release.await(60, TimeUnit.SECONDS); }
                    catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                }
                @Override public String origin(String full) { return HOST.origin(full); }
                @Override public String token() { return ""; }
                @Override public JSONObject author() { pause(++calls); return HOST.author(); }
                @Override JSONObject inspect(String full, TransferControl transfer) {
                    pause(0);
                    return json("fullName", full, "name", "notes", "branch", "main", "size", 4096);
                }
            };
            Workbench app = new Workbench(base.resolve("cancel" + stage).toFile(), isolated, "test", 1);
            try {
                JSONObject job = app.request("import", json(), json("fullName", DEST));
                JSONObject key = json("job", job.getString("job"));
                check(reached.await(120, TimeUnit.SECONDS) && app.downloading(), "clone reached stage " + at);
                if (at > 0) check(app.staging.toFile().list().length == 1, "partial files exist before cancellation " + at);
                if (at == 2) check(app.request("import", key, json()).optString("stage").contains("展开"),
                        "cancellation available in checkout");
                reject(() -> app.request("cancelImport", json("job", "not-this-job"), json()), 404, "ignore stale ticket");
                reject(() -> app.request("import", json(), json("fullName", DEST)), 409, "no overlapping jobs");
                JSONObject cancel = app.request("cancelImport", key, json());
                check(cancel.getString("state").matches("cancelling|cancelled"), "cancellation accepted " + at);
                release.countDown();
                JSONObject result = awaitImport(app, cancel);
                check("cancelled".equals(result.getString("state")) && !app.downloading()
                        && app.staging.toFile().list().length == 0 && !Files.exists(app.projects.resolve(job.getString("id")))
                        && app.files(id("local:随手记")).text("README.md").getString("text").equals(Workbench.GUIDE),
                        "terminal cancellation only after complete isolated cleanup " + at);
                check(app.request("cancelImport", key, json()).optString("state").equals("cancelled"),
                        "repeat cancellation idempotent " + at);
            } finally { release.countDown(); app.stop(); }
        }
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

    static void updateDownloadTests() throws Exception {
        File cache = base.resolve("download-cache").toFile();
        byte[] bytes = new byte[258000];
        new Random(325).nextBytes(bytes);
        JSONObject stable = json("versionName", "1.2.0", "versionCode", 10200, "bytes", bytes.length,
                "apk", "Yunjian-Workspace-1.2.0.apk", "sha256", sha(bytes), "repositoryDownload", true);
        JSONObject info = Hub.updateInfo(stable, 10004);
        String raw = "https://raw.githubusercontent.com/" + Hub.APP_REPO + "/refs/heads/main/downloads/" + info.getString("apk");
        check(ReleaseDownload.allowed(new java.net.URL(raw), info), "project raw HTTPS redirect accepted");
        for (String bad : new String[]{raw.replace("https:", "http:"), raw.replace(Hub.APP_REPO, "other/app"),
                raw.replace(".com/", ".com.example.net/"), raw.replace("https://", "https://user@"),
                raw.replace(".com/", ".com:8080/"), raw + "#fragment", raw.replace("main/downloads", "evil/downloads"),
                "https://github.com/other/project/downloads/" + info.getString("apk"),
                "https://objects.githubusercontent.com/file"}) {
            check(!ReleaseDownload.allowed(new java.net.URL(bad), info), "untrusted or mismatched update URL rejected");
        }
        JSONObject release = Hub.updateInfo(stable.put("repositoryDownload", false), 10004);
        check(ReleaseDownload.allowed(new java.net.URL("https://release-assets.githubusercontent.com/github-production-release-asset/1"), release)
                && !ReleaseDownload.allowed(new java.net.URL(raw), release), "release asset and raw hosts kept separate");
        TransferControl transfer = new TransferControl();
        reject(() -> ReleaseDownload.fetch(info, 10200, cache, transfer, null), 409, "already installed version cannot download");
        long[] received = {0};
        File apk = ReleaseDownload.save(new ByteArrayInputStream(bytes), info, cache, transfer, (count, total) -> {
            if (count <= received[0] || total != bytes.length || count > total) throw new AssertionError("bad progress");
            received[0] = count;
        });
        check(received[0] == bytes.length && Arrays.equals(bytes, Files.readAllBytes(apk.toPath())), "streamed progress and verified bytes");
        Files.delete(apk.toPath());
        reject(() -> ReleaseDownload.save(new ByteArrayInputStream(Arrays.copyOf(bytes, bytes.length - 1)), info, cache, transfer, null),
                409, "truncated APK rejected");
        reject(() -> ReleaseDownload.save(new ByteArrayInputStream(Arrays.copyOf(bytes, bytes.length + 1)), info, cache, transfer, null),
                409, "oversize APK rejected during stream");
        byte[] changed = bytes.clone();
        changed[5] ^= 1;
        reject(() -> ReleaseDownload.save(new ByteArrayInputStream(changed), info, cache, transfer, null),
                409, "tampered APK rejected before installer");
        reject(() -> ReleaseDownload.copyVerified(new ByteArrayInputStream(changed), new ByteArrayOutputStream(), info, transfer, null),
                409, "changed cache rejected at installer boundary");
        try {
            ReleaseDownload.save(new ByteArrayInputStream(bytes), info, cache, transfer, (count, length) -> transfer.cancel());
            throw new AssertionError("did not cancel");
        } catch (CancellationException expected) {
            check(transfer.cancelled() && cache.list().length == 0, "cancel and failed transfers leave no partial APK");
        }
        TransferControl broken = new TransferControl();
        try {
            ReleaseDownload.save(new InputStream() {
                public int read() throws IOException { throw new IOException("simulated interrupted network"); }
            }, info, cache, broken, null);
            throw new AssertionError("expected interrupted stream");
        } catch (IOException expected) {
            check(cache.list().length == 0, "connection failure leaves no partial APK");
        }
        Hub fake = new Hub(null) {
            @Override JSONObject update(long code) throws Exception { return Hub.updateInfo(stable, code); }
        };
        Workbench desk = new Workbench(base.resolve("updates").toFile(), fake, "1.0.4", 10004);
        try {
            reject(() -> desk.takeUpdate(10200), 409, "no install without checking");
            JSONObject displayed = desk.request("update", json(), json());
            displayed.put("url", "https://example.com/fake").put("sha256", "changed");
            reject(() -> desk.takeUpdate(10201), 409, "unknown version cannot be selected");
            JSONObject selected = desk.takeUpdate(10200);
            check(selected.getString("url").equals(release.getString("url")) && selected.getString("sha256").equals(sha(bytes)),
                    "only native release metadata selects update");
            reject(() -> desk.takeUpdate(10200), 409, "checked update consumed once");
        } finally { desk.stop(); }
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
        byte[] previousCatalog = "[{}]".getBytes(UTF8);
        Files.write(desk.cache, previousCatalog);
        reject(() -> desk.connect("invalid"), 400, "invalid replacement blocked locally");
        check(Arrays.equals(previousCatalog, Files.readAllBytes(desk.cache)),
                "failed account verification must leave the offline catalog intact");
        Files.delete(desk.cache);
        JSONObject p = desk.request("newLocal", json(), json("name", "新仓库"));
        JSONObject q = json("repo", p.getString("id"), "path", "README.md");
        JSONObject counts = desk.request("shelf", q, json());
        check(counts.getInt("count") == 1 && counts.getInt("changes") == 1 && counts.length() == 2,
                "shelf returns counts without sending file contents or paths");
        check(desk.request("badges", q, json()).getString("README.md").equals("A")
                && !Files.exists(desk.files(p.getString("id")).tree.resolve(".git")),
                "directory badges leave a new workspace uninitialized");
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
        JSONObject welcome = json("repo", id("local:随手记"));
        JSONObject localReview = upgraded.request("reviewRemoval", welcome, json());
        check(localReview.getBoolean("risk") && localReview.getBoolean("offline"), "only local copy warned");
        reject(() -> upgraded.request("removeLocal", q, removal(localReview)), 409, "confirmation bound to one repository");
        reject(() -> upgraded.request("removeLocal", welcome, removal(localReview).put("confirmed", false)), 400,
                "delete requires confirmation");
        reject(() -> upgraded.request("removeLocal", welcome, removal(localReview).put("fullName", "other")), 400,
                "wrong repository name rejected");
        reject(() -> upgraded.request("clearReceipt", json(), json("receipt", "../projects")), 400, "receipt path guard");
        upgraded.request("removeLocal", welcome, removal(localReview));
        Path receipt = upgraded.removed.toFile().listFiles()[0].toPath();
        write(receipt.resolve("incomplete/objects/partial"), new byte[20]);
        write(upgraded.staging.resolve("abandoned/pack"), new byte[1000]);
        upgraded.stop();
        Workbench restarted = new Workbench(storage, host, "1.0.1", 10001);
        JSONObject after = restarted.request("repositories", json(), json());
        check(after.getJSONArray("repositories").length() == 1 && !Files.exists(restarted.projects.resolve(welcome.getString("repo")))
                && restarted.request("text", q, json()).getString("text").contains("unsynced"),
                "deleted welcome project stays gone across restart, other edits preserved");
        check(after.getJSONArray("removed").length() == 1 && receipt.toFile().list().length == 0
                && restarted.staging.toFile().list().length == 0, "startup resumes interrupted clone and delete cleanup");
        restarted.request("clearReceipt", json(), after.getJSONArray("removed").getJSONObject(0));
        check(restarted.removed.toFile().list().length == 0, "clear receipt only after WebView reconciliation");
        restarted.stop();
    }

    public static void main(String[] args) throws Exception {
        Path parent = args.length > 0 ? Paths.get(args[0]) : Paths.get(System.getProperty("java.io.tmpdir"));
        base = Files.createTempDirectory(parent, "yj-test-");
        try {
            GitEnvironment.install(base.resolve("config").toFile());
            errorTests();
            startupTests();
            localTests();
            wordTests();
            gitTests();
            cancellationTests();
            updateDownloadTests();
            applicationTests();
            System.out.println("All checks passed: " + count);
        } finally { cleanTemp(base.toFile()); }
    }
}
