package io.github.yhyyops.yunjian;

import static io.github.yhyyops.yunjian.Support.*;

import android.app.AlertDialog;
import android.app.Dialog;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.View;
import android.view.Gravity;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import org.json.*;

/** Native controls for the same Git and update services used in the full editor. */
final class NativeGit {
    private final MainActivity owner;
    private final Workbench desk;
    private final Executor executor;
    private final Runnable home, files;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private interface Accept { void show(JSONObject result) throws Exception; }

    NativeGit(MainActivity activity, Workbench workbench, Executor pool, Runnable home, Runnable files) {
        owner = activity;
        desk = workbench;
        executor = pool;
        this.home = home;
        this.files = files;
    }

    private int dp(int n) { return Math.round(n * owner.getResources().getDisplayMetrics().density); }
    private boolean closed() { return owner.isFinishing() || owner.isDestroyed(); }
    private AlertDialog.Builder dialog(String title) { return owner.alert(title); }
    private java.lang.ref.WeakReference<Dialog> review = new java.lang.ref.WeakReference<>(null);
    boolean reviewing() {
        Dialog d = review.get();
        return d != null && d.isShowing();
    }
    private void toast(String msg) { Toast.makeText(owner, msg, Toast.LENGTH_LONG).show(); }
    private void error(Throwable e) {
        dialog("操作未完成").setMessage(safeError(e)).setPositiveButton("知道了", null).show();
    }

    private Dialog run(String label, Callable<JSONObject> task, Accept accept) {
        BayDialog busy = new BayDialog(owner, "云笺 Workspace", label);
        busy.setCancelable(false);
        if (BayView.motion(owner)) {
            ProgressBar bar = new ProgressBar(owner, null, android.R.attr.progressBarStyleHorizontal);
            bar.setIndeterminate(true);
            bar.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(BayDialog.BLUE));
            busy.place(bar, 0);
        } else busy.place(busy.text("请稍候…", 14, BayDialog.SUB, false), 0);
        busy.show();
        perform(busy, task, (progress, data) -> {
            progress.dismiss();
            accept.show(data);
        });
        return busy;
    }

    private interface Step<D extends Dialog> { void show(D progress, JSONObject data) throws Exception; }
    private <D extends Dialog> void perform(D progress, Callable<JSONObject> task, Step<D> step) {
        if (closed()) return;
        executor.execute(() -> {
            try {
                JSONObject result = task.call();
                ui.post(() -> {
                    if (closed()) return;
                    try { step.show(progress, result); }
                    catch (Exception | LinkageError e) { progress.dismiss(); error(e); }
                });
            } catch (Exception | LinkageError e) {
                ui.post(() -> {
                    if (closed()) return;
                    progress.dismiss();
                    error(e);
                });
            }
        });
    }

    private void input(String title, String help, String hint, String ok, Consumer<String> submit) {
        EditText field = new EditText(owner);
        field.setHint(hint);
        field.setTextSize(16);
        field.setSingleLine();
        field.setSaveEnabled(false);
        field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        BayDialog d = new BayDialog(owner,"云笺工作区",title);
        d.place(d.text(help,14,BayDialog.SUB,false),0);
        field.setBackground(d.round(0xffeff5ff,12));
        field.setPadding(dp(12),dp(9),dp(12),dp(9));
        field.setMinHeight(dp(52));
        field.setTextColor(BayDialog.INK);
        field.setHintTextColor(BayDialog.SUB);
        d.place(field,14);
        d.actions(d.button("取消",BayDialog.SUB,0xffeff4fb,d::cancel),d.button(ok,0xffffffff,BayDialog.BLUE,() -> {
            String value = field.getText().toString().trim();
            if (value.isEmpty()) { field.setError("请填写内容"); return; }
            d.dismiss();
            submit.accept(value);
        }));
        d.show();
    }

    void update(String version) {
        run("正在检查更新", () -> desk.request("update", json(), json()), result -> {
            boolean newer = result.getBoolean("newer");
            String text = "本机版本 " + version;
            if (newer) text += "\n\n安装包 " + String.format(Locale.ROOT, "%.2f MiB", result.getLong("bytes") / 1048576.0)
                + "。云笺会自动下载、校验并交给安卓更新，保留本机仓库。若系统要求，请允许云笺安装应用或点「更新」。";
            AlertDialog.Builder d = dialog(newer ? "发现新版本 " + result.getString("versionName") : "已是最新版本")
                .setMessage(text).setNeutralButton("发布记录", (a, w) -> AssetClient.external(owner, Hub.LATEST))
                .setNegativeButton("关闭", null);
            if (newer) d.setPositiveButton("立即更新", (a, w) -> owner.requestUpdate(result.optLong("versionCode"), -1));
            d.show();
        });
    }

    void remove(String id) {
        JSONObject key = json("repo", id);
        run("正在检查本机仓库", () -> desk.request("reviewRemoval", key, json()), r -> {
            String name = r.getString("fullName");
            StringBuilder info = new StringBuilder(name).append("\n\n");
            if (r.optLong("bytes", -1L) >= 0) info.append("本机文件合计  ")
                    .append(android.text.format.Formatter.formatFileSize(owner, r.optLong("bytes"))).append("\n\n");
            info.append(r.optBoolean("offline") ? "这是纯本地仓库，删除后无法从 GitHub 恢复。"
                    : "只删除本机副本，GitHub 上的仓库不受影响。");
            info.append("本机文件、Git 历史、保存记录和草稿会一并清除，无法撤销。完整模式的草稿将在下次打开时清理。");
            if (r.optBoolean("unknown")) info.append("\n\n无法确认 Git 同步状态，请先备份重要文件。");
            if (r.optInt("changes") > 0) info.append("\n尚未提交的文件数  ").append(r.getInt("changes"));
            if (r.optInt("ahead") > 0) info.append("\n比上次同步记录多 ").append(r.getInt("ahead")).append(" 个本地提交，请确认已推送。");
            if (r.optBoolean("ignored")) info.append("\n仓库还有被 Git 忽略的文件。");
            CheckBox confirm = new CheckBox(owner);
            confirm.setText("我确认清除本机内容，包括未同步的改动");
            confirm.setPadding(dp(6), dp(10), dp(14), dp(10));
            FrameLayout box = new FrameLayout(owner);
            box.setPadding(dp(17), 0, dp(8), 0);
            box.addView(confirm);
            AlertDialog d = dialog("从本机删除仓库？").setMessage(info).setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("从本机删除", (a, w) -> {
                    if (confirm.isChecked()) run("正在清理本机文件", () -> desk.request("removeLocal", key,
                        json("token", r.optString("token"), "fullName", name, "confirmed", true, "discard", true)), result -> {
                        home.run();
                        toast(result.optBoolean("clean") ? "已从本机删除 " + name : "已移除仓库，下次打开时将重试清理");
                    });
                }).show();
            Button remove = d.getButton(AlertDialog.BUTTON_POSITIVE);
            remove.setEnabled(false);
            confirm.setOnCheckedChangeListener((v, checked) -> remove.setEnabled(checked));
        });
    }

    private void connect() {
        owner.connectBasic(home);
    }

    void account(String login) {
        if (login.isEmpty()) { connect(); return; }
        BayDialog d = new BayDialog(owner,"GitHub 账号","@" + login);
        d.place(d.text("令牌由 Android Keystore 加密保存在本机。",14,BayDialog.SUB,false),0);
        d.place(d.button("浏览已授权仓库",BayDialog.BLUE,0xffeff5ff,() -> { d.dismiss(); catalog(); }),14);
        d.place(d.button("更换令牌",0xffffffff,BayDialog.BLUE,() -> { d.dismiss(); connect(); }),9);
        d.actions(d.button("关闭",BayDialog.SUB,0xffeff4fb,d::cancel),d.button("断开连接",BayDialog.RED,0xfffff3f4,() -> {
            d.dismiss();
            BayDialog confirm = new BayDialog(owner,"@" + login,"断开此设备上的连接？");
            confirm.place(confirm.text("将清除本机令牌和授权列表。仓库、草稿和未推送的提交都会保留。",14,BayDialog.SUB,false),0);
            confirm.actions(confirm.button("取消",BayDialog.SUB,0xffeff4fb,confirm::cancel),
                confirm.button("确认断开",0xffffffff,BayDialog.RED,() -> {
                    confirm.dismiss();
                    run("正在断开", () -> { desk.signOut(); return json(); }, result -> home.run());
                }));
            confirm.show();
        }));
        d.show();
    }

    void add(boolean connected) {
        BayDialog d = new BayDialog(owner,"我的书架","添加仓库");
        d.place(d.button("输入 GitHub 仓库地址",0xffffffff,BayDialog.BLUE,() -> {
            d.dismiss();
            input("克隆 GitHub 仓库","公开仓库可直接克隆。私有仓库请先连接账号。","所有者/仓库名","查看仓库",
                raw -> inspect(raw.replaceFirst("(?i)^https://github\\.com/", "").replaceFirst("/$", "").replaceFirst("\\.git$", "")));
        }),0);
        d.place(d.button(connected?"浏览已授权仓库":"连接 GitHub 账号",BayDialog.BLUE,0xffedf4ff,() -> {
            d.dismiss();
            if (connected) catalog(); else connect();
        }),9);
        d.place(d.button("新建本地仓库",BayDialog.INK,0xffeff4fb,() -> {
            d.dismiss();
            input("新建本地仓库","仅存放在此设备，可以离线提交。","仓库名称","创建",
                name -> run("正在创建仓库", () -> desk.request("newLocal",json(),json("name",name)),r -> home.run()));
        }),9);
        d.place(d.button("取消",BayDialog.SUB,0xffffffff,d::cancel),6);
        d.show();
    }

    private void catalog() {
        run("正在读取 GitHub 仓库", () -> desk.request("repositories", json("refresh", true), json()), data -> {
            JSONArray catalog = data.getJSONArray("repositories");
            List<String> names = new ArrayList<>();
            for (int i = 0; i < catalog.length(); i++) {
                JSONObject item = catalog.getJSONObject(i);
                if (!item.getBoolean("local")) names.add(item.getString("fullName"));
            }
            if (names.isEmpty()) { toast("暂无可添加的仓库，请检查令牌授权范围"); return; }
            dialog("选择要克隆的仓库").setItems(names.toArray(new String[0]), (d, i) -> inspect(names.get(i)))
                .setNegativeButton("取消", null).show();
        });
    }

    private void inspect(String name) {
        run("正在核对仓库", () -> desk.request("inspect", json(), json("fullName", name)), data -> {
            String full = data.getString("fullName");
            String info = data.getString("visibility").equals("private") ? "私有" : "公开";
            BayDialog d = new BayDialog(owner,"克隆到本机",full);
            d.place(d.text(info + "  ·  " + data.getString("branch") + "  ·  约 "
                    + data.getLong("size") + " KiB",14,BayDialog.BLUE,true),0);
            d.place(d.text("将下载默认分支及其历史记录。",14,BayDialog.SUB,false),8);
            d.actions(d.button("取消",BayDialog.SUB,0xffeff4fb,d::cancel),
                d.button("开始克隆",0xffffffff,BayDialog.BLUE,() -> {
                    d.dismiss();
                    run("正在开始克隆", () -> desk.request("import", json(), json("fullName", full)), this::resumeDownload);
                }));
            d.show();
        });
    }

    void resumeDownload(JSONObject job) throws Exception {
        AlertDialog d = dialog("正在克隆 " + job.optString("fullName"))
                .setMessage("正在连接…").setCancelable(false).setNegativeButton("取消下载", null).show();
        Button stop = d.getButton(AlertDialog.BUTTON_NEGATIVE);
        stop.setOnClickListener(v -> {
            stop.setEnabled(false);
            d.setMessage("正在停止下载并清理临时文件…");
            try { desk.cancelImport(job.optString("job")); }
            catch (Exception e) { if (!closed() && d.isShowing()) { stop.setEnabled(true); error(e); } }
        });
        progress(d, job);
    }

    private void progress(AlertDialog d, JSONObject r) throws Exception {
        switch (r.getString("state")) {
            case "ready": d.dismiss(); home.run(); toast("仓库已保存到本机"); return;
            case "cancelled": d.dismiss(); home.run(); toast(r.getString("message")); return;
            case "failed": throw new Problem(400, r.getString("message"));
            case "pending": case "cancelling":
                int count = r.optInt("total");
                Button stop = d.getButton(AlertDialog.BUTTON_NEGATIVE);
                if (r.optString("state").equals("cancelling")) stop.setEnabled(false);
                d.setMessage(!stop.isEnabled() ? "正在停止下载并清理临时文件…" :
                        r.getString("stage") + (count > 0 ? "   " + r.optInt("completed") + " / " + count : "…")
                        + "\n取消下载会清理本次克隆的临时文件。");
                String job = r.getString("job");
                ui.postDelayed(() -> perform(d, () -> desk.request("import", json("job", job), json()), this::progress), 500);
                return;
            default: throw new Problem(500, "请重新查看仓库列表");
        }
    }

    private void command(String repo, String title, Callable<JSONObject> request, Accept success) {
        Dialog progress = run(title, () -> desk.request("git", json("repo", repo), request.call()).getJSONObject("result"), success);
        review = new java.lang.ref.WeakReference<>(progress);
    }

    void sync(String repo) { status(repo, false); }
    private void status(String repo, boolean check) {
        command(repo, check ? "正在检查远端" : "正在读取本机改动",
            () -> json("action", check ? "check" : "status"), data -> panel(repo, new GitReview(data)));
    }

    private void action(LinearLayout list, AlertDialog panel, String title, Runnable go) {
        Button button = new Button(owner);
        button.setText(title);
        button.setAllCaps(false);
        button.setTextColor(0xff235ae6);
        button.setBackgroundResource(android.R.drawable.list_selector_background);
        button.setPadding(dp(8), 0, dp(8), 0);
        button.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        button.setOnClickListener(v -> { panel.dismiss(); go.run(); });
        list.addView(button, -1, dp(49));
    }

    private void panel(String repo, GitReview s) {
        LinearLayout list = new LinearLayout(owner);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(16), dp(8), dp(16), dp(4));
        TextView text = new TextView(owner);
        text.setText(s.summary());
        text.setTextColor(0xff38455e);
        text.setTextSize(15);
        text.setLineSpacing(dp(4), 1);
        text.setPadding(dp(8), dp(4), dp(8), dp(8));
        list.addView(text);
        ScrollView scroll = new ScrollView(owner);
        scroll.addView(list);
        AlertDialog panel = dialog("Git 同步").setView(scroll).setNegativeButton("关闭", null).create();
        if (s.canPull()) action(list, panel, s.diverged() ? "拉取并合并" : "拉取更新", () -> review(repo, s, false));
        if (s.canPush()) action(list, panel, "推送到 GitHub", () -> review(repo, s, true));
        if (s.remote) action(list, panel, s.checked ? "重新检查远端" : "检查远端", () -> status(repo, true));
        if (!s.block.isEmpty() || s.changes.length() != s.selectable.length())
            action(list, panel, "查看受限改动", () -> disabled(repo, s));
        if (s.block.isEmpty() && s.selectable.length() > 0) {
            action(list, panel, "查看差异", () -> diff(repo, s));
            action(list, panel, "勾选提交", () -> choose(repo, s));
        }
        if (!s.head.isEmpty()) action(list, panel, "最近提交", () -> dialog("最近提交").setMessage(s.log("recent"))
            .setPositiveButton("返回", (d, w) -> panel(repo, s)).show());
        review = new java.lang.ref.WeakReference<>(panel);
        panel.show();
    }

    private void disabled(String repo, GitReview s) {
        StringBuilder rows = new StringBuilder(s.block);
        for (int i = 0; i < s.changes.length(); i++) {
            JSONObject row = s.changes.optJSONObject(i);
            if (!row.optString("disabled").isEmpty())
                rows.append('\n').append(GitReview.item(row)).append(" · ").append(row.optString("disabled"));
        }
        dialog("受限改动").setMessage(rows.toString().trim()).setPositiveButton("返回", (d, w) -> panel(repo, s)).show();
    }

    private String[] items(GitReview s) {
        String[] rows = new String[s.selectable.length()];
        for (int i = 0; i < rows.length; i++) rows[i] = GitReview.item(s.selectable.optJSONObject(i));
        return rows;
    }

    private void diff(String repo, GitReview s) {
        dialog("查看差异").setItems(items(s), (d, index) -> {
            JSONObject row = s.selectable.optJSONObject(index);
            command(repo, "正在比较", () -> s.request("diff").put("files", new JSONArray().put(row)), data -> {
                StringBuilder body = new StringBuilder(data.optString("notice"));
                if (data.has("lines")) {
                    body.append("+").append(data.optInt("plus")).append("   −").append(data.optInt("minus")).append("\n\n");
                    JSONArray lines = data.getJSONArray("lines");
                    for (int i = 0; i < lines.length(); i++) body.append(lines.getString(i)).append('\n');
                    if (data.optBoolean("truncated")) body.append("\n预览已截断，提交会包含完整文件。");
                }
                AlertDialog view = dialog(row.getString("path")).setMessage(body)
                    .setNegativeButton("返回", (a, w) -> panel(repo, s))
                    .setPositiveButton("勾选提交", (a, w) -> choose(repo, s)).show();
                TextView text = view.findViewById(android.R.id.message);
                if (text != null) { text.setTypeface(Typeface.MONOSPACE); text.setTextSize(14); }
            });
        }).setNegativeButton("返回", (d, w) -> panel(repo, s)).show();
    }

    private void choose(String repo, GitReview s) {
        boolean[] checked = new boolean[s.selectable.length()];
        AlertDialog d = dialog("选择要提交的改动").setMultiChoiceItems(items(s), checked,
                (a, index, value) -> checked[index] = value)
            .setNegativeButton("返回", (a, w) -> panel(repo, s)).setPositiveButton("继续", null).show();
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            JSONArray selected = new JSONArray();
            for (int i = 0; i < checked.length; i++) if (checked[i]) selected.put(s.selectable.optJSONObject(i));
            if (selected.length() < 1 || selected.length() > 500) { toast("请选择 1 至 500 项改动"); return; }
            d.dismiss();
            input("提交到本机 · " + s.branch, s.author + "\n\n" + GitReview.entries(selected),
                "填写提交说明", "本地提交", note -> command(repo, "正在提交",
                    () -> s.request("commit").put("files", selected).put("message", note),
                    result -> { toast(result.getString("message")); sync(repo); }));
        });
    }

    private void review(String repo, GitReview s, boolean push) {
        command(repo, "正在核对两端差异", () -> s.review(push), details ->
            dialog(push ? "确认推送到 GitHub？" : (s.diverged() ? "确认拉取并合并？" : "确认拉取更新？"))
                .setMessage(s.preview(push, details)).setNegativeButton("取消", null)
                .setPositiveButton(push ? "确认推送" : "确认拉取", (d, w) ->
                    command(repo, push ? "正在推送" : "正在拉取", () -> s.confirm(push), result -> {
                        toast(result.getString("message"));
                        if (result.optBoolean("updated")) files.run();
                        else sync(repo);
                    })).show());
    }
}
