package io.github.yhyyops.yunjian;

import static io.github.yhyyops.yunjian.Support.*;

import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import org.eclipse.jgit.api.*;
import org.eclipse.jgit.api.MergeCommand.FastForwardMode;
import org.eclipse.jgit.diff.*;
import org.eclipse.jgit.lib.*;
import org.eclipse.jgit.merge.Merger;
import org.eclipse.jgit.merge.MergeStrategy;
import org.eclipse.jgit.revwalk.*;
import org.eclipse.jgit.transport.*;
import org.eclipse.jgit.treewalk.*;
import org.eclipse.jgit.util.io.DisabledOutputStream;
import org.json.*;

/** All mutations are serialized with editor writes. The WebView supplies neither remotes nor credentials. */
final class GitOps {
    interface Host {
        String origin(String fullName);
        String token() throws Exception;
        JSONObject author();
    }
    private final LocalFiles files;
    private final Host host;
    private final String branch, remote, fullName, ref, tracking;
    private final ProgressMonitor progress;
    private final TransferControl transfer;

    GitOps(LocalFiles files, JSONObject project, Host host, ProgressMonitor progress) throws Exception {
        this(files, project, host, progress, null);
    }

    GitOps(LocalFiles files, JSONObject project, Host host, ProgressMonitor progress, TransferControl transfer) throws Exception {
        this.transfer = transfer;
        this.files = files;
        this.host = host;
        this.progress = progress == null ? NullProgressMonitor.INSTANCE : progress;
        branch = project.getString("branch");
        fullName = project.getString("fullName");
        remote = project.optBoolean("offline") ? "" : host.origin(fullName);
        ref = "refs/heads/" + branch;
        tracking = "refs/remotes/origin/" + branch;
        require(!branch.startsWith("-") && Repository.isValidRefName(ref), 400, "分支名称无效");
    }

    private void identity(Repository r) throws Exception {
        JSONObject a = host.author();
        StoredConfig c = r.getConfig();
        c.setString("user", null, "name", a.getString("name"));
        c.setString("user", null, "email", a.getString("email"));
        c.save();
    }

    void initialize() throws Exception {
        try (Git git = Git.init().setDirectory(files.tree.toFile()).setInitialBranch(branch).call()) {
            Repository repo = git.getRepository();
            StoredConfig c = repo.getConfig();
            c.setBoolean("core", null, "symlinks", false);
            c.setBoolean("core", null, "filemode", false);
            c.setBoolean("core", null, "autocrlf", false);
            c.setString("core", null, "hooksPath", "/dev/null");
            c.setString("http", null, "followRedirects", "false");
            c.setBoolean("http", null, "sslVerify", true);
            c.setInt("pack", null, "threads", 1);
            c.setInt("gc", null, "auto", 0);
            if (!remote.isEmpty()) {
                c.setString("remote", "origin", "url", remote);
                c.setString("remote", "origin", "fetch", "+" + ref + ":" + tracking);
                c.setString("branch", branch, "remote", "origin");
                c.setString("branch", branch, "merge", ref);
            }
            identity(repo);
            if (!remote.isEmpty()) {
                ObjectId head = fetch(git);
                if (transfer != null) transfer.check();
                if (head != null) {
                    progress.beginTask("正在展开文件", ProgressMonitor.UNKNOWN);
                    merge(git, null, head, false);
                    progress.endTask();
                }
            }
        }
    }

    private <T extends TransportCommand<T,?>> T auth(T cmd) throws Exception {
        require(!remote.isEmpty(), 400, "本地仓库未连接 GitHub");
        String token = host.token();
        if (token != null && !token.isEmpty())
            cmd.setCredentialsProvider(new UsernamePasswordCredentialsProvider("x-access-token", token));
        if (transfer != null) {
            transfer.check();
            cmd.setTransportConfigCallback(transport -> {
                transfer.check();
                if (transport instanceof TransportHttp)
                    ((TransportHttp)transport).setHttpConnectionFactory(transfer.gitHttp);
            });
        }
        cmd.setTimeout(transfer == null ? 90 : 30);
        return cmd;
    }

    private ObjectId fetch(Git git) throws Exception {
        Repository repo = git.getRepository();
        require(!remote.isEmpty() && remote.equals(repo.getConfig().getString("remote", "origin", "url"))
                && repo.getConfig().getString("remote", "origin", "pushurl") == null, 409, "仓库地址已变化，停止同步");
        Collection<Ref> heads = auth(git.lsRemote().setRemote(remote).setHeads(true)).call();
        boolean exists = false;
        for (Ref h : heads) if (h.getName().equals(ref)) { exists = true; break; }
        if (!exists) {
            require(repo.resolve(tracking) != null || heads.isEmpty() || repo.resolve(Constants.HEAD) != null,
                    409, "默认分支已更改，请重新添加仓库");
            return null;
        }
        FetchResult result = auth(git.fetch().setRemote(remote).setRefSpecs(new RefSpec("+" + ref + ":" + tracking))
            .setCheckFetchedObjects(true).setTagOpt(TagOpt.NO_TAGS).setProgressMonitor(progress)).call();
        Ref adv = result.getAdvertisedRef(ref);
        ObjectId current = repo.resolve(tracking);
        require(adv != null && adv.getObjectId().equals(current), 409, "GitHub 分支出现变化，请刷新");
        return current;
    }

    private static String hexId(ObjectId id) { return id == null ? "" : id.name(); }

    private static int logs(Repository repo, ObjectId head, ObjectId omit, JSONArray out, int limit) throws Exception {
        if (head == null || head.equals(omit)) return 0;
        int n = 0;
        try (RevWalk walk = new RevWalk(repo)) {
            walk.markStart(walk.parseCommit(head));
            if (omit != null) walk.markUninteresting(walk.parseCommit(omit));
            for (RevCommit c : walk) {
                if (n++ < limit) {
                    String subject = c.getShortMessage();
                    out.put(json("hash", c.name(), "subject", subject.substring(0, Math.min(240, subject.length())),
                        "timestamp", c.getCommitTime()));
                }
                if (limit == 12 && n >= limit) break;
            }
        }
        return n;
    }

    /** Small badges only. Do not fetch, rewrite the index, or load blob contents on the shelf. */
    JSONObject badges() throws Exception {
        JSONObject paths = new JSONObject();
        if (!Files.isRegularFile(files.tree.resolve(".git/HEAD"))) return paths;
        try (Git git = Git.open(files.tree.toFile())) {
            Status st = git.status().call();
            Set<String> changed = new TreeSet<>(st.getUncommittedChanges());
            changed.addAll(st.getUntracked());
            for (String path : changed) {
                if (paths.length() >= 1500) break;
                if (!LocalFiles.permitted(path)) continue;
                String kind = st.getConflicting().contains(path) ? "U" :
                    st.getMissing().contains(path) || st.getRemoved().contains(path) ? "D" :
                    st.getUntracked().contains(path) || st.getAdded().contains(path) ? "A" : "M";
                paths.put(path, kind);
            }
        }
        return paths;
    }

    /** Read local refs only. Never fetch, initialize or push during removal. */
    JSONObject removalStatus() throws Exception {
        try (Git git = Git.open(files.tree.toFile())) {
            Repository repo = git.getRepository();
            require(ref.equals(repo.getFullBranch()), 409, "当前分支已变化");
            ObjectId head = repo.resolve(Constants.HEAD), last = repo.resolve(tracking);
            Status status = git.status().call();
            Set<String> changed = new HashSet<>(status.getUncommittedChanges());
            changed.addAll(status.getUntracked());
            int ahead = logs(repo, head, last, new JSONArray(), 0);
            return json("changes", changed.size(), "ignored", !status.getIgnoredNotInIndex().isEmpty(),
                    "ahead", ahead, "unknown", !repo.getRepositoryState().equals(RepositoryState.SAFE));
        }
    }

    private String version(Path path) throws Exception {
        if (!Files.exists(path)) return "deleted";
        if (!Files.isRegularFile(path)) return "";
        MessageDigest hash = MessageDigest.getInstance("SHA-256");
        try (InputStream stream = Files.newInputStream(path)) {
            byte[] b = new byte[32768];
            for (int n; (n = stream.read(b)) >= 0; ) hash.update(b, 0, n);
        }
        return hex(hash.digest());
    }

    private JSONObject status(Git git, boolean check) throws Exception {
        Repository repo = git.getRepository();
        ObjectId head = repo.resolve(Constants.HEAD);
        ObjectId other = check ? fetch(git) : null;
        Status st = git.status().call();
        String block = !repo.getRepositoryState().equals(RepositoryState.SAFE) || !st.getConflicting().isEmpty()
            ? "仓库有未完成的合并或冲突，请先处理" : "";
        JSONArray local = new JSONArray(), incoming = new JSONArray(), outgoing = new JSONArray();
        logs(repo, head, null, local, 12);
        int behind = check ? logs(repo, other, head, incoming, 30) : 0;
        int ahead = check ? logs(repo, head, other, outgoing, 30) : 0;
        JSONArray rows = new JSONArray();
        int hidden = 0;
        Set<String> names = new TreeSet<>(st.getUncommittedChanges());
        names.addAll(st.getUntracked());
        for (String path : names) {
            if (rows.length() >= 1500 || !LocalFiles.permitted(path)) { hidden++; continue; }
            Path p;
            try { p = files.resolve(path); }
            catch (Problem ex) { hidden++; continue; }
            boolean added = st.getAdded().contains(path) || st.getUntracked().contains(path);
            boolean staged = st.getChanged().contains(path) || st.getAdded().contains(path) || st.getRemoved().contains(path);
            boolean conflict = st.getConflicting().contains(path);
            boolean missing = st.getMissing().contains(path) || st.getRemoved().contains(path);
            String type = conflict ? "conflict" : missing ? "deleted" : added ? "added" : "modified";
            String disabled = conflict ? "待处理冲突" : Files.isDirectory(p) ? "不支持子模块" :
                Files.isRegularFile(p) && Files.size(p) > LocalFiles.IMPORT_LIMIT ? "超过 64 MB" :
                staged && (st.getModified().contains(path) || st.getMissing().contains(path)) ? "文件仅部分暂存" : "";
            rows.put(json("path", path, "kind", type, "staged", staged, "disabled", disabled,
                    "version", disabled.isEmpty() ? version(p) : ""));
        }
        return json("branch", branch, "fullName", fullName, "remoteAvailable", !remote.isEmpty(),
            "remoteMissing", check && other == null && repo.resolve(tracking) != null,
            "head", hexId(head), "remoteHead", hexId(other), "checked", check, "block", block,
            "author", host.author(), "recent", local, "changes", rows, "hidden", hidden, "incoming", incoming,
            "outgoing", outgoing, "behind", behind, "ahead", ahead);
    }

    private List<String> selection(Git git, JSONObject req) throws Exception {
        JSONObject state = status(git, false);
        require(state.getString("block").isEmpty(), 409, state.getString("block"));
        JSONArray changes = state.getJSONArray("changes"), selected = req.getJSONArray("files");
        require(selected.length() > 0 && selected.length() <= 500, 400, "请选择 1 至 500 项改动");
        Map<String,String> valid = new HashMap<>();
        for (int i = 0; i < changes.length(); i++) {
            JSONObject row = changes.getJSONObject(i);
            if (row.optString("disabled").isEmpty()) valid.put(row.getString("path"), row.getString("version"));
        }
        List<String> paths = new ArrayList<>();
        for (int i = 0; i < selected.length(); i++) {
            JSONObject row = selected.getJSONObject(i);
            String path = row.getString("path");
            require(row.getString("version").equals(valid.remove(path)), 409, "所选文件已变化，请刷新后重新核对");
            paths.add(path);
        }
        return paths;
    }

    private JSONObject commit(Git git, JSONObject req) throws Exception {
        List<String> paths = selection(git, req);
        String note = req.getString("message").trim();
        require(!note.isEmpty() && note.length() <= 1800 && note.indexOf('\0') < 0, 400, "请填写有效的提交说明");
        identity(git.getRepository());
        if (GitPartial.requested(req.getJSONArray("files")))
            return GitPartial.commit(git.getRepository(), files, ref, req, note);
        AddCommand add = git.add();
        CommitCommand commit = git.commit().setMessage(note).setNoVerify(true).setSign(false).setAllowEmpty(false);
        boolean hasFiles = false;
        for (String path : paths) {
            if (Files.isRegularFile(files.resolve(path))) { add.addFilepattern(path); hasFiles = true; }
            commit.setOnly(path);
        }
        if (hasFiles) add.call();
        RevCommit saved = commit.call();
        return json("commit", saved.name(), "message", "已在平板提交 " + paths.size() + " 个文件");
    }

    private JSONObject diff(Git git, JSONObject req, ObjectId head) throws Exception {
        String path = selection(git, req).get(0);
        Repository repo = git.getRepository();
        return GitPatch.describe(GitPatch.working(repo, head, files.resolve(path), path, repo.readDirCache()));
    }

    private static final int HISTORY_LIMIT = 100;

    /** Only commits reachable from the current branch and paths visible in
     *  their first-parent comparison can be requested by the WebView. */
    private JSONObject history(Repository repo, JSONObject req, ObjectId head) throws Exception {
        String hash = req.optString("hash");
        JSONArray entries = new JSONArray();
        if (head == null) return json("entries", entries, "more", false);
        try (RevWalk walk = new RevWalk(repo)) {
            walk.markStart(walk.parseCommit(head));
            for (RevCommit c : walk) {
                if (entries.length() == HISTORY_LIMIT) {
                    if (hash.isEmpty()) return json("entries", entries, "more", true);
                    break;
                }
                String title = c.getShortMessage();
                entries.put(json("hash", c.name(), "timestamp", c.getCommitTime(),
                        "subject", title.substring(0, Math.min(title.length(), 240))));
                if (!c.name().equals(hash)) continue;
                ObjectId parent = c.getParentCount() == 0 ? null : c.getParent(0).getId();
                JSONObject summary = review(repo, parent, c.getId());
                if (!req.has("path")) return summary.put("merge", c.getParentCount() > 1);
                String path = req.getString("path");
                JSONArray visible = summary.getJSONArray("files");
                for (int i = 0; i < visible.length(); i++) if (path.equals(visible.getJSONObject(i).getString("path"))) {
                    return GitPatch.describe(GitPatch.compare(GitPatch.blob(repo, parent, path),
                            GitPatch.blob(repo, c.getId(), path), false));
                }
                throw new Problem(404, "该提交中没有可预览的文件");
            }
        }
        require(hash.isEmpty(), 404, "本地历史中未找到此提交");
        return json("entries", entries, "more", false);
    }

    private static AbstractTreeIterator iterator(Repository r, ObjectId commit, ObjectReader reader) throws Exception {
        if (commit == null) return new EmptyTreeIterator();
        CanonicalTreeParser tree = new CanonicalTreeParser();
        tree.reset(reader, r.resolve(commit.name() + "^{tree}"));
        return tree;
    }

    private JSONObject review(Repository repo, ObjectId from, ObjectId to) throws Exception {
        JSONArray list = new JSONArray();
        int hidden = 0, total = 0;
        try (DiffFormatter fmt = new DiffFormatter(DisabledOutputStream.INSTANCE);
                ObjectReader reader = repo.newObjectReader()) {
            fmt.setRepository(repo);
            for (DiffEntry e : fmt.scan(iterator(repo, from, reader), iterator(repo, to, reader))) {
                total++;
                String path = e.getChangeType() == DiffEntry.ChangeType.DELETE ? e.getOldPath() : e.getNewPath();
                if (!LocalFiles.permitted(path)) { hidden++; continue; }
                String kind = e.getChangeType() == DiffEntry.ChangeType.ADD ? "added" :
                        e.getChangeType() == DiffEntry.ChangeType.DELETE ? "deleted" : "modified";
                if (list.length() < 160) list.put(json("kind", kind, "path", path));
            }
        }
        return json("files", list, "total", total, "hidden", hidden);
    }

    private void merge(Git git, ObjectId head, ObjectId source, boolean confirmed) throws Exception {
        Repository repo = git.getRepository();
        boolean diverged = false;
        if (head != null) try (RevWalk walk = new RevWalk(repo)) {
            diverged = !walk.isMergedInto(walk.parseCommit(head), walk.parseCommit(source));
        }
        if (diverged) {
            require(confirmed, 409, "两端都有更新，请确认合并");
            Merger dry = MergeStrategy.RECURSIVE.newMerger(repo, true);
            require(dry.merge(head, source), 409, "两端改动冲突，已停止合并，工作区文件保持原样。请先在完整 Git 客户端解决冲突。");
        }
        identity(repo);
        org.eclipse.jgit.api.MergeResult result = git.merge().include("origin/" + branch, source)
                .setProgressMonitor(progress)
                .setStrategy(MergeStrategy.RECURSIVE)
                .setFastForward(diverged ? FastForwardMode.FF : FastForwardMode.FF_ONLY).call();
        require(result.getMergeStatus().isSuccessful(), 409, "拉取未完成，请刷新并检查文件状态");
    }

    JSONObject execute(JSONObject req) throws Exception {
        String action = req.getString("action");
        try (Git git = Git.open(files.tree.toFile())) {
            Repository repo = git.getRepository();
            require(ref.equals(repo.getFullBranch()), 409, "当前分支已变化，请重新打开仓库");
            if (action.equals("status") || action.equals("check")) return status(git, action.equals("check"));
            ObjectId head = repo.resolve(Constants.HEAD);
            require(hexId(head).equals(req.optString("head")) && branch.equals(req.optString("branch")),
                    409, "本地分支已变化，请刷新后重试");
            if (action.equals("commit")) return commit(git, req);
            if (action.equals("diff")) return diff(git, req, head);
            if (action.equals("history")) return history(repo, req, head);
            require(action.matches("review|push|pull") && !remote.isEmpty(), 400, "无效 Git 操作");
            ObjectId other = fetch(git);
            require(hexId(other).equals(req.getString("remoteHead")), 409, "远端在核对期间有更新，请刷新后重试");
            require(repo.getRepositoryState() == RepositoryState.SAFE, 409, "仓库状态不允许同步");
            boolean push = action.equals("push") || action.equals("review") && "push".equals(req.optString("direction"));
            if (push) {
                require(head != null && !head.equals(other), 409, "没有新的提交可推送");
                if (other != null) try (RevWalk walk = new RevWalk(repo)) {
                    require(walk.isMergedInto(walk.parseCommit(other), walk.parseCommit(head)), 409, "请先拉取 GitHub 上的更新");
                }
                if (action.equals("review")) return review(repo, other, head);
                require(req.optBoolean("confirmed") && fullName.equals(req.optString("destination"))
                        && (other == null) == req.optBoolean("create"), 400, "请核对推送目标并确认");
                RefLeaseSpec lease = new RefLeaseSpec(ref, other == null ? ObjectId.zeroId().name() : other.name());
                Iterable<PushResult> results = auth(git.push().setRemote(remote)
                    .setRefSpecs(new RefSpec(ref + ":" + ref)).setRefLeaseSpecs(lease).setForce(false)).call();
                boolean ok = false;
                for (PushResult result : results) {
                    RemoteRefUpdate update = result.getRemoteUpdate(ref);
                    ok |= update != null && (update.getStatus() == RemoteRefUpdate.Status.OK
                        || update.getStatus() == RemoteRefUpdate.Status.UP_TO_DATE);
                }
                require(ok, 409, "GitHub 拒绝了推送，请检查分支保护、权限与远端状态");
                return json("message", "已推送到 GitHub", "commit", head.name());
            }
            require(other != null && !other.equals(head), 409, "没有可拉取的更新");
            require(git.status().call().isClean(), 409, "本地有未提交的改动，请先妥善处理");
            if (action.equals("review")) return review(repo, head, other);
            merge(git, head, other, req.optBoolean("merge"));
            return json("message", "已拉取并更新本地文件", "updated", true);
        }
    }
}
