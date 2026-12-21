package io.github.yhyyops.yunjian;

import static io.github.yhyyops.yunjian.Support.*;

import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.*;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.util.*;
import java.util.concurrent.Executor;
import org.json.*;

/** An independent, WebView-free way to reach local files and export work. */
final class BasicEditor {
    private static final int INK = 0xff18223d, MUTED = 0xff53617d, BLUE = 0xff4354da;
    private static final int PAPER = 0xfff4f6fc, TINT = 0xffe9edff;
    private final MainActivity owner;
    private final Workbench desk;
    private final Executor executor;
    private final FrameLayout frame;
    private final String reason;
    private LinearLayout column;
    private TextView subtitle;
    private EditText editor;
    private Button save;
    private String repo, project, path, revision, original;
    private boolean busy;
    private int screen;
    private interface Accept { void show(JSONObject result) throws Exception; }

    BasicEditor(MainActivity activity, Workbench workbench, Executor pool, FrameLayout frame, String why) {
        this.owner = activity;
        this.desk = workbench;
        this.executor = pool;
        this.frame = frame;
        this.reason = why;
    }

    private int dp(int n) { return (int)(n * owner.getResources().getDisplayMetrics().density + .5f); }

    private GradientDrawable fill(int color, int radius) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(radius));
        return bg;
    }

    private TextView label(String text, int size, int color, boolean bold) {
        TextView v = new TextView(owner);
        v.setText(text);
        v.setTextSize(size);
        v.setTextColor(color);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        return v;
    }

    private Button button(String title, boolean primary, Runnable action) {
        Button b = new Button(owner);
        b.setText(title);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setPadding(dp(13), 0, dp(13), 0);
        b.setTextColor(primary ? Color.WHITE : BLUE);
        b.setBackground(fill(primary ? BLUE : TINT, 11));
        b.setOnClickListener(v -> { if (!busy) action.run(); });
        return b;
    }

    private void place(LinearLayout line, View child, int width, int height, float weight, int left, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(width, height, weight);
        p.setMargins(dp(left), dp(top), 0, 0);
        line.addView(child, p);
    }

    private void tip(String msg) { Toast.makeText(owner, msg, Toast.LENGTH_LONG).show(); }

    private void dismissKeyboard() {
        if (frame.getWindowToken() != null)
            owner.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(frame.getWindowToken(), 0);
    }

    private void header(int level, String title, String detail, Button... actions) {
        dismissKeyboard();
        screen = level;
        editor = null;
        original = null;
        frame.removeAllViews();
        frame.setBackgroundColor(PAPER);
        column = new LinearLayout(owner);
        column.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(owner.getResources().getConfiguration().screenWidthDp >= 700 ? 30 : 12);
        column.setPadding(pad, dp(12), pad, dp(12));
        frame.addView(column, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout bar = new LinearLayout(owner);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        place(column, bar, -1, dp(58), 0, 0, 0);
        if (level > 0) {
            Button back = button("‹", false, this::back);
            back.setTextSize(26);
            back.setContentDescription("返回");
            place(bar, back, dp(42), dp(44), 0, 0, 0);
        } else {
            ImageView icon = new ImageView(owner);
            icon.setImageResource(owner.getApplicationInfo().icon);
            place(bar, icon, dp(44), dp(44), 0, 0, 0);
        }
        LinearLayout titles = new LinearLayout(owner);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView name = label(title, level == 2 ? 16 : 19, INK, true);
        subtitle = label(detail, 12, MUTED, false);
        for (TextView t : new TextView[]{name, subtitle}) {
            t.setSingleLine();
            t.setEllipsize(TextUtils.TruncateAt.END);
            titles.addView(t);
        }
        place(bar, titles, 0, -2, 1, 10, 0);
        for (Button b : actions) place(bar, b, -2, dp(44), 0, 6, 0);
    }

    private void request(String route, JSONObject query, JSONObject data, Accept success) {
        if (busy) return;
        busy = true;
        executor.execute(() -> {
            try {
                JSONObject r = desk.request(route, query, data);
                owner.runOnUiThread(() -> {
                    if (owner.isFinishing() || owner.isDestroyed()) return;
                    busy = false;
                    try { success.show(r); }
                    catch (Exception e) { tip(safeError(e)); }
                });
            } catch (Exception | LinkageError e) {
                owner.runOnUiThread(() -> {
                    busy = false;
                    if (!owner.isFinishing() && !owner.isDestroyed()) tip(safeError(e));
                });
            }
        });
    }

    private interface ItemClick { void select(int index); }

    private void list(List<String> names, List<String> descriptions, boolean search, ItemClick click) {
        final List<Integer> shown = new ArrayList<>();
        for (int i = 0; i < names.size(); i++) shown.add(i);
        ListView view = new ListView(owner);
        view.setDivider(null);
        view.setDividerHeight(dp(5));
        view.setBackground(fill(Color.WHITE, 16));
        view.setPadding(dp(6), dp(6), dp(6), dp(6));
        BaseAdapter adapter = new BaseAdapter() {
            public int getCount() { return shown.size(); }
            public Object getItem(int i) { return names.get(shown.get(i)); }
            public long getItemId(int i) { return shown.get(i); }
            public View getView(int index, View reused, ViewGroup parent) {
                int i = shown.get(index);
                LinearLayout row = (LinearLayout)reused;
                if (row == null) {
                    row = new LinearLayout(owner);
                    row.setOrientation(LinearLayout.VERTICAL);
                    row.setPadding(dp(14), dp(11), dp(14), dp(11));
                    TextView top = label("", 16, INK, true);
                    top.setSingleLine();
                    top.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                    row.addView(top);
                    row.addView(label("", 13, MUTED, false));
                }
                ((TextView)row.getChildAt(0)).setText(names.get(i));
                ((TextView)row.getChildAt(1)).setText(descriptions.get(i));
                return row;
            }
        };
        view.setAdapter(adapter);
        view.setOnItemClickListener((p, v, i, id) -> {
            if (!busy && i < shown.size()) click.select(shown.get(i));
        });
        if (search) {
            EditText field = new EditText(owner);
            field.setSingleLine();
            field.setTextSize(15);
            field.setHint("按文件名或路径筛选");
            field.setBackground(fill(Color.WHITE, 12));
            field.setPadding(dp(16), 0, dp(16), 0);
            field.addTextChangedListener(new Changes() {
                public void afterTextChanged(Editable e) {
                    String query = e.toString().trim().toLowerCase(Locale.ROOT);
                    shown.clear();
                    for (int i = 0; i < names.size(); i++)
                        if (names.get(i).toLowerCase(Locale.ROOT).contains(query)) shown.add(i);
                    adapter.notifyDataSetChanged();
                    subtitle.setText("本机文本  ·  " + shown.size() + " 个文件");
                }
            });
            place(column, field, -1, dp(46), 0, 0, 10);
        }
        TextView empty = label(search ? "没有匹配的文本，可新建文件" : "暂无本地仓库", 15, MUTED, false);
        empty.setGravity(Gravity.CENTER);
        place(column, empty, -1, 0, 1, 0, 12);
        view.setEmptyView(empty);
        place(column, view, -1, 0, 1, 0, 12);
        column.setFocusableInTouchMode(true);
        column.requestFocus();
    }

    void home() {
        header(0, "云笺 Workspace", "基础编辑器  ·  本机仓库", button("完整模式", true, () -> {
            if (owner instanceof QuickEditActivity) {
                owner.startActivity(new Intent(owner, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
                owner.finish();
            } else owner.recreate();
        }));
        String info = reason.isEmpty() ? "" : reason + "\n";
        TextView note = label(info + "可以直接编辑、保存和导出本机文本。预览和 Git 同步请使用完整模式。", 14, MUTED, false);
        note.setLineSpacing(dp(4), 1);
        note.setPadding(dp(16), dp(12), dp(16), dp(12));
        note.setBackground(fill(TINT, 14));
        place(column, note, -1, -2, 0, 0, 10);
        place(column, label("我的仓库", 18, INK, true), -1, -2, 0, 3, 18);
        request("repositories", json(), json(), data -> {
            JSONArray repos = data.getJSONArray("repositories");
            List<String> ids = new ArrayList<>(), titles = new ArrayList<>(), notes = new ArrayList<>();
            for (int i = 0; i < repos.length(); i++) {
                JSONObject p = repos.getJSONObject(i);
                if (!p.optBoolean("local")) continue;
                ids.add(p.getString("id"));
                titles.add(p.getString("fullName"));
                notes.add((p.optBoolean("offline") ? "本地仓库" : "GitHub 本地副本") + "  ·  " + p.getString("branch"));
            }
            list(titles, notes, false, i -> { repo = ids.get(i); project = titles.get(i); files(); });
            Button releases = button("云笺 " + data.getString("version") + "  ·  查看 GitHub 发布记录", false,
                    () -> AssetClient.external(owner, Hub.LATEST));
            place(column, releases, -1, dp(46), 0, 0, 12);
        });
    }

    private void files() {
        request("list", json("repo", repo), json(), result -> {
            List<String> names = new ArrayList<>(), notes = new ArrayList<>();
            JSONArray items = result.getJSONArray("files");
            for (int i = 0; i < items.length(); i++) {
                JSONObject file = items.getJSONObject(i);
                if (!LocalFiles.textKind(file.optString("kind"))) continue;
                names.add(file.getString("path"));
                notes.add((file.optBoolean("writable") ? "可编辑" : "只读") + "  ·  " + file.getLong("size") + " B");
            }
            header(1, project, "本机文本  ·  " + names.size() + " 个文件", button("新建", true, this::create));
            list(names, notes, true, i -> open(names.get(i)));
        });
    }

    private void create() {
        EditText name = new EditText(owner);
        name.setHint("例如  笔记.md");
        name.setSingleLine();
        new AlertDialog.Builder(owner).setTitle("新建文本文件").setView(name)
            .setNegativeButton("取消", null).setPositiveButton("创建", (d, w) -> {
                String file = name.getText().toString().trim();
                request("create", json("repo", repo), json("path", file, "text", ""), data -> open(file));
            }).show();
    }

    private abstract static class Changes implements TextWatcher {
        public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
        public void onTextChanged(CharSequence s, int start, int before, int count) {}
    }

    private void open(String file) {
        request("text", json("repo", repo, "path", file), json(), result -> {
            path = file;
            revision = result.getString("version");
            boolean writable = result.getBoolean("writable");
            Button export = button("导出", false, () -> owner.exportText(repo, path, editor.getText().toString()));
            save = button("保存", true, () -> persist(false));
            header(2, file, writable ? "已保存到本机" : "只读", export, save);
            save.setVisibility(writable ? View.VISIBLE : View.GONE);
            editor = new EditText(owner);
            editor.setBackground(fill(Color.WHITE, 16));
            editor.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE |
                                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            editor.setTextSize(16);
            editor.setTextColor(INK);
            editor.setTypeface(Typeface.MONOSPACE);
            editor.setGravity(Gravity.TOP | Gravity.START);
            editor.setPadding(dp(18), dp(16), dp(18), dp(16));
            editor.setLineSpacing(dp(4), 1);
            editor.setSaveEnabled(false);
            editor.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
            original = result.getString("text");
            editor.setText(original);
            if (!writable) {
                editor.setKeyListener(null);
                editor.setTextIsSelectable(true);
            }
            editor.addTextChangedListener(new Changes() {
                public void afterTextChanged(Editable e) { subtitle.setText("有未保存的修改"); }
            });
            place(column, editor, -1, 0, 1, 0, 12);
            column.setFocusableInTouchMode(true);
            column.requestFocus();
        });
    }

    private void persist(boolean close) {
        String snapshot = editor.getText().toString();
        request("save", json("repo", repo), json("path", path, "text", snapshot, "version", revision), result -> {
            revision = result.getString("version");
            original = snapshot;
            if (snapshot.contentEquals(editor.getText())) {
                subtitle.setText("已保存到本机");
                if (close) files();
            } else subtitle.setText("有未保存的修改");
        });
    }

    boolean back() {
        if (busy) return true;
        if (screen == 0) return false;
        if (screen == 1) home();
        else if (editor == null || original.contentEquals(editor.getText())) files();
        else new AlertDialog.Builder(owner).setTitle("保存修改后返回？").setMessage(path)
            .setPositiveButton("保存后返回", (d, w) -> persist(true))
            .setNeutralButton("放弃修改", (d, w) -> files()).setNegativeButton("取消", null).show();
        return true;
    }
}
