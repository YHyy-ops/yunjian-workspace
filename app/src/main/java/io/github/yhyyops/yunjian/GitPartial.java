package io.github.yhyyops.yunjian;

import static io.github.yhyyops.yunjian.Support.*;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import org.eclipse.jgit.dircache.*;
import org.eclipse.jgit.lib.*;
import org.eclipse.jgit.treewalk.*;
import org.eclipse.jgit.treewalk.filter.PathFilter;
import org.json.*;

/** Prepare a commit from HEAD plus the reviewed paths. A separate locked index
 *  keeps unrelated staged paths. No temporary version is written to the worktree. */
final class GitPartial {
    private GitPartial() {}

    static boolean requested(JSONArray files) throws JSONException {
        for (int i = 0; i < files.length(); i++) if (files.getJSONObject(i).has("hunks")) return true;
        return false;
    }

    private static DirCacheEditor.PathEdit edit(String path, ObjectId blob, FileMode mode) {
        if (blob == null) return new DirCacheEditor.DeletePath(path);
        return new DirCacheEditor.PathEdit(path) {
            @Override public void apply(DirCacheEntry entry) {
                entry.setFileMode(mode);
                entry.setObjectId(blob);
                // Force a content comparison. A skipped edit may have exactly
                // the same length and timestamp as its committed counterpart.
                entry.setLength(0);
                entry.setLastModified(java.time.Instant.EPOCH);
            }
        }.setReplace(false);
    }

    private static void prepare(Repository repo, ObjectInserter objects, LocalFiles files, ObjectId head,
            DirCache index, DirCacheEditor tree, DirCacheEditor cache, JSONObject row) throws Exception {
        String path = row.getString("path");
        Path file = files.resolve(path);
        ObjectId blob = null;
        FileMode mode = null;
        if (row.has("hunks")) {
            DirCacheEntry entry = index.getEntry(path);
            GitPatch patch = GitPatch.working(repo, head, file, path, index);
            require(patch != null && entry != null && row.optJSONArray("hunks") != null,
                    400, "分段提交只适用于已跟踪的文本文件");
            byte[] selected = patch.selected(row.getJSONArray("hunks"));
            blob = objects.insert(Constants.OBJ_BLOB, selected);
            mode = entry.getFileMode();
        } else if (Files.isRegularFile(file)) {
            // Whole files in a mixed selection use the same clean filters as git add.
            try (TreeWalk walk = new TreeWalk(repo)) {
                int idx = walk.addTree(new DirCacheIterator(index));
                FileTreeIterator work = new FileTreeIterator(repo);
                work.setDirCacheIterator(walk, idx);
                int disk = walk.addTree(work);
                walk.setRecursive(true);
                walk.setFilter(PathFilter.create(path));
                require(walk.next() && path.equals(walk.getPathString()), 409, "所选文件已变化");
                WorkingTreeIterator entry = walk.getTree(disk, WorkingTreeIterator.class);
                require(entry != null, 409, "所选文件已变化");
                mode = entry.getIndexFileMode(walk.getTree(idx, DirCacheIterator.class));
                require(mode == FileMode.REGULAR_FILE || mode == FileMode.EXECUTABLE_FILE, 409, "无法提交特殊文件");
                long bytes = entry.getEntryContentLength();
                try (InputStream input = entry.openEntryStream()) {
                    blob = objects.insert(Constants.OBJ_BLOB, bytes, input);
                }
            }
        } else {
            require("deleted".equals(row.getString("version")), 409, "所选文件已变化");
        }
        tree.add(edit(path, blob, mode));
        cache.add(edit(path, blob, mode));
    }

    static JSONObject commit(Repository repo, LocalFiles files, String ref, JSONObject request, String note) throws Exception {
        ObjectId head = repo.resolve(Constants.HEAD);
        require(head != null && head.name().equals(request.getString("head")), 409, "请重新核对本地提交");
        ObjectId old = repo.resolve("HEAD^{tree}");
        JSONArray rows = request.getJSONArray("files");
        DirCache index = repo.lockDirCache();
        try (ObjectReader reader = repo.newObjectReader(); ObjectInserter objects = repo.newObjectInserter()) {
            DirCache snapshot = DirCache.read(reader, old);
            DirCacheEditor tree = snapshot.editor(), cache = index.editor();
            for (int i = 0; i < rows.length(); i++)
                prepare(repo, objects, files, head, index, tree, cache, rows.getJSONObject(i));
            tree.finish();
            cache.finish();
            ObjectId next = snapshot.writeTree(objects);
            require(!next.equals(old), 409, "选择的片段没有实际改动");
            PersonIdent author = new PersonIdent(repo);
            CommitBuilder commit = new CommitBuilder();
            commit.setParentId(head);
            commit.setTreeId(next);
            commit.setAuthor(author);
            commit.setCommitter(author);
            commit.setMessage(note);
            ObjectId saved = objects.insert(commit);
            objects.flush();
            // index.write() only writes the locked temporary index. Publish it
            // after the expected-head check, never on a rejected ref update.
            index.write();
            RefUpdate update = repo.updateRef(ref);
            update.setExpectedOldObjectId(head);
            update.setNewObjectId(saved);
            update.setRefLogMessage("commit: " + note.split("\n", 2)[0], false);
            require(update.update() == RefUpdate.Result.FAST_FORWARD, 409, "分支已变化，请重新核对");
            require(index.commit(), 500, "本地提交已创建，但暂存区未能更新，请刷新检查");
            return json("commit", saved.name(), "message", "已提交所选改动，跳过的片段保留在本机");
        } finally {
            index.unlock();
        }
    }
}
