package io.github.yhyyops.yunjian;

import static io.github.yhyyops.yunjian.Support.*;

import org.json.*;

/** Immutable view of one status check. GitOps revalidates the snapshot before each write. */
final class GitReview {
    final JSONObject state;
    final JSONArray changes, selectable;
    final String branch, name, head, remoteHead, block, author;
    final boolean remote, checked, missing;
    final int hidden, ahead, behind;

    GitReview(JSONObject s) throws JSONException {
        state = s;
        branch = s.getString("branch");
        name = s.getString("fullName");
        head = s.getString("head");
        remoteHead = s.getString("remoteHead");
        remote = s.getBoolean("remoteAvailable");
        checked = s.getBoolean("checked");
        missing = s.getBoolean("remoteMissing");
        block = s.getString("block");
        hidden = s.getInt("hidden");
        ahead = s.getInt("ahead");
        behind = s.getInt("behind");
        JSONObject user = s.getJSONObject("author");
        author = user.getString("name") + "  <" + user.getString("email") + ">";
        changes = s.getJSONArray("changes");
        selectable = new JSONArray();
        for (int i = 0; i < changes.length(); i++) {
            JSONObject item = changes.getJSONObject(i);
            if (item.optString("disabled").isEmpty()) selectable.put(item);
        }
    }

    static String shortId(String id) { return id.substring(0, Math.min(8, id.length())); }
    boolean clean() { return changes.length() == 0 && hidden == 0; }
    boolean diverged() { return ahead > 0 && behind > 0; }
    boolean canPull() { return remote && checked && !missing && block.isEmpty() && clean() && behind > 0; }
    boolean canPush() { return remote && checked && !missing && block.isEmpty() && behind == 0 && ahead > 0; }

    JSONObject request(String action) {
        return json("action", action, "head", head, "branch", branch, "remoteHead", remoteHead);
    }

    JSONObject review(boolean push) throws JSONException {
        require(push ? canPush() : canPull(), 409, "请重新检查远端和本机改动");
        return request("review").put("direction", push ? "push" : "pull");
    }

    JSONObject confirm(boolean push) throws JSONException {
        require(push ? canPush() : canPull(), 409, "请重新检查远端和本机改动");
        return push ? request("push").put("confirmed", true).put("destination", name).put("create", remoteHead.isEmpty())
                    : request("pull").put("merge", diverged());
    }

    String summary() {
        StringBuilder out = new StringBuilder(name).append("  ·  ").append(branch).append("\n")
            .append(head.isEmpty() ? "还没有提交" : "本机 " + shortId(head)).append("  ·  ")
            .append(clean() ? "工作区干净" : (changes.length() + hidden) + " 项改动");
        if (hidden > 0) out.append("\n").append(hidden).append(" 项受保护或超出列表上限");
        if (changes.length() != selectable.length())
            out.append("\n").append(changes.length() - selectable.length()).append(" 项暂时无法提交");
        if (!block.isEmpty()) out.append("\n").append(block);
        if (!remote) return out.append("\n仅保存在本机，未关联 GitHub").toString();
        if (!checked) return out.append("\n检查远端后可拉取或推送").toString();
        if (missing) return out.append("\n远端分支已被移除，请先在 GitHub 核对").toString();
        if (remoteHead.isEmpty()) out.append("\n首次推送会创建远端分支");
        if (ahead + behind == 0) out.append(head.isEmpty() ? "\n远端仓库为空" : "\n本地提交与 GitHub 一致");
        else out.append("\n待拉取 ").append(behind).append("  ·  待推送 ").append(ahead);
        if (behind > 0 && !clean()) out.append("\n请先处理本地改动，再拉取更新");
        if (diverged()) out.append("\n两端都有新提交，需要先拉取并合并");
        return out.toString();
    }

    static String item(JSONObject row) {
        String kind = row.optString("kind");
        String verb = kind.equals("added") ? "新增" : kind.equals("deleted") ? "删除" :
                      kind.equals("conflict") ? "冲突" : "修改";
        return verb + "   " + row.optString("path");
    }

    static String entries(JSONArray rows) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            out.append(item(row)).append('\n');
        }
        return out.toString();
    }

    String log(String key) {
        JSONArray rows = state.optJSONArray(key);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            out.append(shortId(row.optString("hash"))).append("   ").append(row.optString("subject")).append('\n');
        }
        return out.toString();
    }

    String preview(boolean push, JSONObject details) throws JSONException {
        int total = details.getInt("total"), omitted = details.getInt("hidden");
        JSONArray files = details.getJSONArray("files");
        String key = push ? "outgoing" : "incoming";
        int count = push ? ahead : behind;
        StringBuilder out = new StringBuilder(name).append("  ·  ").append(branch).append('\n');
        if (push) {
            if (remoteHead.isEmpty()) out.append("将在 GitHub 创建此分支。\n");
            out.append("上传已提交的版本 ").append(shortId(head)).append("，未提交的改动留在本机。");
        } else {
            out.append("将拉取 ").append(shortId(remoteHead)).append(" 并更新本机文件。");
            if (diverged()) out.append("\n将与本地提交合并，遇到冲突会停止。下方为两端文件差异。");
        }
        out.append("\n\n").append(count).append(" 个提交");
        if (count > state.getJSONArray(key).length()) out.append("，仅列最近 30 个");
        out.append('\n').append(log(key)).append("\n").append(total).append(" 个文件有差异");
        if (omitted > 0) out.append("\n含 ").append(omitted).append(" 个受保护路径，未显示名称");
        if (total > files.length() + omitted) out.append("\n列表未完整显示");
        return out.append("\n").append(entries(files)).toString();
    }
}
