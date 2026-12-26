package io.github.yhyyops.yunjian;

import static io.github.yhyyops.yunjian.Support.*;

import java.io.ByteArrayOutputStream;
import java.nio.file.*;
import java.util.BitSet;
import org.eclipse.jgit.diff.*;
import org.eclipse.jgit.dircache.*;
import org.eclipse.jgit.lib.*;
import org.eclipse.jgit.treewalk.*;
import org.eclipse.jgit.treewalk.filter.PathFilter;
import org.json.*;

/** Same bounded comparison for local edits, historical blobs and commit selection.
 *  Only edit numbers cross the bridge. Rebuild exact bytes from the two snapshots. */
final class GitPatch {
    private static final int MAX_LINES = 520, MAX_WIDTH = 1800;
    private static final String LIMIT = "大文件、二进制或非 UTF-8 内容不支持逐行预览。";
    private final Lines a, b;
    private final EditList edits;
    private final boolean selectable;

    private static final class Lines extends RawText {
        Lines(byte[] data) { super(data); }

        void append(ByteArrayOutputStream out, int from, int to) {
            // RawText uses 1-based line offsets and a final end-of-buffer offset.
            // Include the original line terminators, BOM and any unterminated last line.
            int start = lines.get(from + 1), end = lines.get(to + 1);
            out.write(content, start, end - start);
        }
    }

    private GitPatch(byte[] old, byte[] next, boolean partial) {
        a = new Lines(old);
        b = new Lines(next);
        require(a.size() + b.size() <= 100000, 413, LIMIT);
        edits = new HistogramDiff().diff(RawTextComparator.DEFAULT, a, b);
        selectable = partial && edits.size() > 1;
    }

    static byte[] blob(Repository repo, ObjectId commit, String path) throws Exception {
        if (commit == null) return new byte[0];
        try (TreeWalk tw = TreeWalk.forPath(repo, path, repo.resolve(commit.name() + "^{tree}"))) {
            if (tw == null) return new byte[0];
            if (tw.getFileMode(0).getObjectType() != Constants.OBJ_BLOB) return null;
            ObjectLoader obj = repo.open(tw.getObjectId(0), Constants.OBJ_BLOB);
            return obj.getSize() <= LocalFiles.TEXT_LIMIT ? obj.getBytes(LocalFiles.TEXT_LIMIT) : null;
        }
    }

    static GitPatch compare(byte[] old, byte[] next, boolean partial) {
        if (old == null || next == null || RawText.isBinary(old) || RawText.isBinary(next)) return null;
        try {
            if (string(old).indexOf('\0') >= 0 || string(next).indexOf('\0') >= 0) return null;
            return new GitPatch(old, next, partial);
        } catch (Problem incompatible) { return null; }
    }

    /** Patch selection uses original workspace bytes. Leave normalization, LFS,
     *  custom filters and mode changes to the ordinary whole-file path. */
    private static boolean direct(Repository repo, String path, DirCache cache) throws Exception {
        try (TreeWalk tw = new TreeWalk(repo)) {
            int index = tw.addTree(new DirCacheIterator(cache));
            FileTreeIterator work = new FileTreeIterator(repo);
            work.setDirCacheIterator(tw, index);
            int disk = tw.addTree(work);
            tw.setRecursive(true);
            tw.setOperationType(TreeWalk.OperationType.CHECKIN_OP);
            tw.setFilter(PathFilter.create(path));
            if (!tw.next() || !path.equals(tw.getPathString())) return false;
            WorkingTreeIterator entry = tw.getTree(disk, WorkingTreeIterator.class);
            return entry != null && entry.getIndexFileMode(tw.getTree(index, DirCacheIterator.class)) == tw.getFileMode(index)
                    && tw.getEolStreamType(TreeWalk.OperationType.CHECKIN_OP) == CoreConfig.EolStreamType.DIRECT
                    && !tw.getAttributes().containsKey("filter")
                    && !tw.getAttributes().containsKey("working-tree-encoding")
                    && !tw.getAttributes().containsKey("ident");
        }
    }

    static GitPatch working(Repository repo, ObjectId head, Path file, String path, DirCache cache) throws Exception {
        DirCacheEntry index = cache.getEntry(path);
        boolean exists = Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS);
        if (exists && Files.size(file) > LocalFiles.TEXT_LIMIT) return null;
        boolean tracked = false;
        if (exists && index != null && head != null && index.getFileMode().getObjectType() == Constants.OBJ_BLOB) {
            try (TreeWalk tw = TreeWalk.forPath(repo, path, repo.resolve(head.name() + "^{tree}"))) {
                tracked = tw != null && tw.getObjectId(0).equals(index.getObjectId())
                        && tw.getFileMode(0).equals(index.getFileMode())
                        && (index.getFileMode() == FileMode.REGULAR_FILE || index.getFileMode() == FileMode.EXECUTABLE_FILE);
            }
        }
        return compare(blob(repo, head, path), exists ? bytes(Files.newInputStream(file), LocalFiles.TEXT_LIMIT) : new byte[0],
                tracked && direct(repo, path, cache));
    }

    static JSONObject describe(GitPatch patch) throws Exception {
        if (patch == null) return json("notice", LIMIT);
        JSONObject data = patch.preview();
        if (patch.edits.isEmpty()) data.put("notice", "没有文本差异，可能只有文件属性或空文件发生变化。");
        return data;
    }

    private JSONObject preview() throws Exception {
        int plus = 0, minus = 0;
        for (Edit e : edits) { plus += e.getLengthB(); minus += e.getLengthA(); }
        JSONArray lines = new JSONArray(), hunks = new JSONArray();
        boolean clipped = false;
        for (int i = 0; i < edits.size(); i++) {
            if (lines.length() >= MAX_LINES) { clipped = true; break; }
            Edit e = edits.get(i);
            // Split the common lines at the midpoint between adjacent edits.
            int left = e.getBeginA() - (i > 0 ? edits.get(i - 1).getEndA() : 0);
            int right = (i + 1 < edits.size() ? edits.get(i + 1).getBeginA() : a.size()) - e.getEndA();
            int pre = Math.min(3, i > 0 ? left / 2 : left);
            int post = Math.min(3, i + 1 < edits.size() ? (right + 1) / 2 : right);
            int startA = e.getBeginA() - pre, startB = e.getBeginB() - pre;
            int countA = pre + e.getLengthA() + post, countB = pre + e.getLengthB() + post;
            lines.put("@@ -" + (startA + (countA == 0 ? 0 : 1)) + "," + countA
                + " +" + (startB + (countB == 0 ? 0 : 1)) + "," + countB + " @@");
            int start = lines.length();
            int count = pre + e.getLengthA() + e.getLengthB() + post;
            for (int j = 0; j < count; j++) {
                if (lines.length() >= MAX_LINES) { clipped = true; break; }
                boolean before = j < pre, removed = !before && j < pre + e.getLengthA();
                boolean added = !removed && !before && j < count - post;
                Lines source = before || removed ? a : b;
                int at = before || removed ? startA + j : startB + j - e.getLengthA();
                String text = source.getString(at);
                if (text.endsWith("\r")) text = text.substring(0, text.length() - 1);
                if (text.length() > MAX_WIDTH) { text = text.substring(0, MAX_WIDTH) + "…"; clipped = true; }
                lines.put((removed ? "-" : added ? "+" : " ") + text);
                if (at == source.size() - 1 && source.isMissingNewlineAtEnd()) lines.put("\\ 文件末尾没有换行");
            }
            hunks.put(json("id", i, "start", start, "end", lines.length(), "old", startA + 1, "next", startB + 1));
        }
        return json("lines", lines, "hunks", hunks, "plus", plus, "minus", minus,
                "truncated", clipped, "partial", selectable && !clipped);
    }

    byte[] selected(JSONArray selected) throws Exception {
        require(selectable && !preview().getBoolean("truncated"), 409, "当前文件不支持分段提交，请重新核对");
        require(selected.length() > 0 && selected.length() < edits.size(), 400, "请选择部分改动，或按整个文件提交");
        BitSet pick = new BitSet();
        for (int i = 0; i < selected.length(); i++) {
            Object item = selected.get(i);
            require(item instanceof Integer, 400, "改动编号无效");
            int id = (Integer) item;
            require(id >= 0 && id < edits.size() && !pick.get(id), 400, "改动编号已失效或重复");
            pick.set(id);
        }
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        int at = 0;
        for (int i = 0; i < edits.size(); i++) {
            if (!pick.get(i)) continue;
            Edit edit = edits.get(i);
            a.append(result, at, edit.getBeginA());
            b.append(result, edit.getBeginB(), edit.getEndB());
            at = edit.getEndA();
        }
        a.append(result, at, a.size());
        return result.toByteArray();
    }
}
