package io.github.yhyyops.yunjian;

import static io.github.yhyyops.yunjian.Support.*;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import org.eclipse.jgit.lib.ProgressMonitor;
import org.json.*;

/** Projects are published by atomic rename. A failed clone cannot replace a working tree. */
final class Workbench {
    final Path root, projects, cache, staging;
    final Hub hub;
    private final ExecutorService downloads = Executors.newSingleThreadExecutor();
    private final String version;
    private final long code;
    private volatile Download job;
    private boolean gitReady;

    Workbench(File base, Hub hub, String version, long code) throws Exception {
        root = base.toPath().toAbsolutePath();
        this.hub = hub;
        this.version = version;
        this.code = code;
        projects = Files.createDirectories(root.resolve("projects"));
        staging = Files.createDirectories(root.resolve("staging"));
        cache = root.resolve("catalog.json");
        File[] abandoned = staging.toFile().listFiles();
        if (abandoned != null) for (File child : abandoned) cleanTemp(child);
        if (!Files.exists(projects.resolve(id("local:随手记")))) newLocal("随手记", true);
    }

    private synchronized void prepareGit() {
        if (!gitReady) {
            GitEnvironment.install(root.resolve("git-config").toFile());
            gitReady = true;
        }
    }

    synchronized void signOut() throws Exception {
        Files.deleteIfExists(cache);
        hub.session.signOut();
    }

    synchronized void connect(String token) throws Exception {
        Files.deleteIfExists(cache);
        hub.connect(token);
    }

    private JSONObject newLocal(String name, boolean welcome) throws Exception {
        name = name.trim();
        require(name.length() > 0 && name.length() <= 50 && LocalFiles.permitted(name) && !name.contains("/"),
                400, "请输入 1 至 50 个字符的项目名称，不含斜杠");
        String key = id("local:" + name);
        require(!Files.exists(projects.resolve(key)), 409, "此名称已存在，请换一个名字");
        JSONObject project = json("id", key, "branch", "main", "name", name, "fullName", name,
            "local", true, "offline", true, "pins", new JSONArray().put("README.md"));
        Path dir = Files.createTempDirectory(staging, "local-");
        try {
            String body = welcome ? GUIDE : "# " + name + "\n\n";
            write(dir.resolve("tree/README.md"), body.getBytes(UTF8));
            write(dir.resolve("project.json"), project.toString().getBytes(UTF8));
            Files.move(dir, projects.resolve(key), StandardCopyOption.ATOMIC_MOVE);
        } finally { cleanTemp(dir.toFile()); }
        return project;
    }

    private Path projectDir(String id) {
        require(id.matches("[0-9a-f]{24}"), 400, "项目编号无效");
        Path dir = projects.resolve(id);
        require(Files.isRegularFile(dir.resolve("project.json")) && Files.isDirectory(dir.resolve("tree")), 404, "未找到项目");
        return dir;
    }

    private JSONObject meta(String id) throws Exception {
        return new JSONObject(string(Files.readAllBytes(projectDir(id).resolve("project.json"))));
    }

    LocalFiles files(String id) { return new LocalFiles(projectDir(id)); }

    synchronized JSONObject importFile(String id, String name, InputStream data) throws Exception {
        return files(id).importFile(name, data);
    }

    private JSONObject repositories(boolean refresh) throws Exception {
        JSONArray all = new JSONArray();
        Set<String> names = new HashSet<>();
        List<JSONObject> locals = new ArrayList<>();
        File[] folders = projects.toFile().listFiles();
        if (folders != null) for (File folder : folders) {
            if (!folder.getName().matches("[a-f0-9]{24}")) continue;
            JSONObject p = meta(folder.getName());
            locals.add(p);
            if (!p.optBoolean("offline")) names.add(p.getString("fullName").toLowerCase(Locale.ROOT));
        }
        locals.sort(Comparator.comparing(p -> p.optString("name").toLowerCase(Locale.ROOT)));
        for (JSONObject p : locals) all.put(p);
        boolean signed = !hub.session.identity().optString("login").isEmpty();
        if (signed) {
            JSONArray catalog = new JSONArray();
            if (refresh) {
                catalog = hub.catalog();
                write(cache, catalog.toString().getBytes(UTF8));
            } else if (Files.isRegularFile(cache)) {
                catalog = new JSONArray(string(Files.readAllBytes(cache)));
            }
            for (int i = 0; i < catalog.length(); i++) {
                JSONObject p = catalog.getJSONObject(i);
                if (!names.contains(p.getString("fullName").toLowerCase(Locale.ROOT))) all.put(p);
            }
        }
        return json("canClone", true, "repositories", all, "login", hub.session.identity().optString("login"),
                "version", version, "versionCode", code);
    }

    private final class Download implements ProgressMonitor, Runnable {
        final String ticket = UUID.randomUUID().toString();
        final String fullName;
        final String key;
        volatile String stage = "连接 GitHub";
        volatile String state = "pending";
        volatile String message = "";
        volatile int done, total;
        Download(String name) {
            hub.origin(name);
            fullName = name;
            key = id("git:" + name);
        }
        public void start(int tasks) {}
        public void beginTask(String name, int count) {
            if (name.contains("展开")) stage = "正在展开文件";
            else if (name.toLowerCase(Locale.ROOT).contains("resolv")) stage = "正在整理提交";
            else stage = "正在下载对象";
            done = 0; total = count;
        }
        public void update(int n) { done += n; }
        public void endTask() { done = total; }
        public boolean isCancelled() { return Thread.currentThread().isInterrupted(); }
        JSONObject info() {
            return json("job", ticket, "fullName", fullName, "id", key, "stage", stage, "message", message,
                    "completed", done, "total", total, "state", state);
        }
        public void run() {
            Path dir = null;
            try {
                JSONObject p = hub.inspect(fullName).put("id", key).put("local", true);
                require(id("git:" + p.getString("fullName")).equals(key), 409, "仓库名称已更改，请重新添加");
                stage = "正在检查本机存储";
                long available = root.toFile().getUsableSpace();
                long estimated = p.optLong("size") * 2048L + 50_000_000L;
                // File.getUsableSpace() can return zero if the filesystem cannot report a value.
                // Let the actual write report ENOSPC when no estimate is available.
                if (available > 0 && available <= estimated) {
                    throw new Problem(413, "预计需要约 " + ((estimated + 1048575) / 1048576)
                            + " MiB，云笺当前可用 " + (available / 1048576) + " MiB。请释放空间后重试。");
                }
                dir = Files.createTempDirectory(staging, "clone-");
                Files.createDirectories(dir.resolve("tree"));
                prepareGit();
                stage = "正在获取远端分支";
                new GitOps(new LocalFiles(dir), p, hub, this).initialize();
                stage = "正在保存仓库";
                done = total = 0;
                write(dir.resolve("project.json"), p.toString().getBytes(UTF8));
                Files.move(dir, projects.resolve(key), StandardCopyOption.ATOMIC_MOVE);
                state = "ready";
            } catch (Exception | LinkageError e) {
                message = stage.replaceFirst("^正在", "") + "失败。" + safeError(e);
                state = "failed";
            } finally { if (dir != null) cleanTemp(dir.toFile()); }
        }
    }

    synchronized JSONObject request(String route, JSONObject params, JSONObject data) throws Exception {
        switch (route) {
            case "repositories": return repositories(params.optBoolean("refresh"));
            case "newLocal": return newLocal(data.getString("name"), false);
            case "inspect": return hub.inspect(data.getString("fullName"));
            case "update": return hub.update(code);
            case "import":
                if (params.has("job")) {
                    require(job != null && job.ticket.equals(params.optString("job")), 404, "下载任务已结束");
                } else {
                    require(job == null || !job.state.equals("pending"), 409, "请等待当前下载完成");
                    Download next = new Download(data.getString("fullName"));
                    require(!Files.exists(projects.resolve(next.key)), 409, "仓库已有本地副本");
                    job = next;
                    downloads.submit(next);
                }
                return job.info();
        }
        String id = params.getString("repo");
        LocalFiles local = files(id);
        JSONObject project = meta(id);
        switch (route) {
            case "list": return json("branch", project.getString("branch"), "files", local.list());
            case "text": return local.text(params.getString("path"));
            case "create": case "save": return local.save(data, route.equals("create"));
            case "history": return local.history(params.getString("path"), params.optString("id"));
            case "git":
                prepareGit();
                GitOps git = new GitOps(local, project, hub, null);
                if (project.optBoolean("offline") && !Files.exists(local.tree.resolve(".git/HEAD"))) git.initialize();
                return json("state", "done", "result", git.execute(data));
            default: throw new Problem(404, "操作不可用");
        }
    }

    void stop() { downloads.shutdownNow(); }

    static final String GUIDE = "# 你好，云笺\n\n"
        + "这里是你平板上的第一个本地仓库。点上方的 **编辑**，写下想法，然后轻点 **保存**。"
        + "你可以离线使用这个仓库。\n\n"
        + "## 今天的计划\n\n"
        + "- 在左侧新建 Markdown 笔记或代码文件\n"
        + "- 切到分栏模式，边写边预览\n"
        + "- 打开「Git 同步」，勾选文件，创建一次本地提交\n\n"
        + "## 把 GitHub 项目带到平板\n\n"
        + "点左上角回到首页，在右上角连接 GitHub。点「添加仓库」，输入仓库地址并确认克隆。"
        + "有了本地副本，即使断网也能继续工作。\n\n"
        + "> 保存、提交和推送是三步独立操作。卸载应用或清除数据前，请先推送改动或导出文件。\n\n"
        + "## 试试数学公式\n\n"
        + "$$E = mc^2$$\n\n"
        + "### 留给自己的笔记\n\n从这里开始写吧。\n";
}
