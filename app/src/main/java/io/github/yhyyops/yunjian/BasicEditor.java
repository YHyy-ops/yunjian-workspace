package io.github.yhyyops.yunjian;

import static io.github.yhyyops.yunjian.Support.*;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.*;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.util.*;
import java.util.concurrent.Executor;
import org.json.*;

/** An independent, WebView-free way to edit local files and synchronize with GitHub. */
final class BasicEditor {
    private static final int INK = 0xff18223d, MUTED = 0xff53617d, BLUE = 0xff235ae6;
    private static final int PAPER = 0xfff4f9ff, TINT = 0xffe8f2ff;
    private final MainActivity owner;
    private final Workbench desk;
    private final Executor executor;
    private final FrameLayout frame;
    private final String reason;
    private final NativeGit git;
    private LinearLayout column;
    private TextView subtitle;
    private EditText editor;
    private Button save;
    private String repo, project, path, revision, original;
    private boolean busy;
    private int screen;
    private Place restoring;
    private interface Accept { void show(JSONObject result) throws Exception; }

    BasicEditor(MainActivity activity, Workbench workbench, Executor pool, FrameLayout frame, String why) {
        this.owner = activity;
        this.desk = workbench;
        this.executor = pool;
        this.frame = frame;
        this.reason = why;
        this.git = new NativeGit(owner, desk, executor, this::home, this::files);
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
        BayDialog.styleButton(b, primary ? Color.WHITE : BLUE, primary ? BLUE : TINT);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setPadding(dp(13), 0, dp(13), 0);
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
        if (level != 0) restoring = null;
        editor = null;
        original = null;
        frame.removeAllViews();
        frame.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xffdbf2ff, PAPER, 0xffeaf7fa}));
        column = new LinearLayout(owner);
        column.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(owner.getResources().getConfiguration().screenWidthDp >= 700 ? 30 : 12);
        column.setPadding(pad, dp(12), pad, dp(12));
        frame.addView(column, new FrameLayout.LayoutParams(-1, -1));
        if (BayView.motion(owner) && restoring == null) {
            column.setAlpha(.72f);
            column.setTranslationY(dp(6));
            column.animate().alpha(1).translationY(0).setDuration(180).start();
        }
        LinearLayout bar = new LinearLayout(owner);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        place(column, bar, -1, dp(58), 0, 0, 0);
        if (level > 0) {
            Button back = button("‹", false, this::back);
            back.setTextSize(26);
            back.setContentDescription("返回");
            place(bar, back, dp(46), dp(46), 0, 0, 0);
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
                    catch (Exception e) { restoring = null; tip(safeError(e)); }
                });
            } catch (Exception | LinkageError e) {
                owner.runOnUiThread(() -> {
                    busy = false;
                    restoring = null;
                    if (!owner.isFinishing() && !owner.isDestroyed()) tip(safeError(e));
                });
            }
        });
    }

    private interface ItemClick { void select(int index); }

    private void list(List<String> names, List<String> descriptions, boolean search, ItemClick click) {
        list(names, descriptions, search, click, null);
    }

    private void list(List<String> names, List<String> descriptions, boolean search, ItemClick click, ItemClick remove) {
        final List<Integer> shown = new ArrayList<>();
        for (int i = 0; i < names.size(); i++) shown.add(i);
        ListView view = new ListView(owner);
        view.setDivider(new ColorDrawable(Color.TRANSPARENT));
        view.setDividerHeight(dp(6));
        view.setPadding(dp(8), dp(8), dp(8), dp(8));
        view.setDrawSelectorOnTop(true);
        FrameLayout shelf = new FrameLayout(owner);
        shelf.setBackground(fill(Color.WHITE, 18));
        shelf.setClipToOutline(true);
        // The coast stays still under the scrolling list. Opaque paper keeps
        // every row readable even with very large system fonts.
        BayView coast = new BayView(owner,false);
        coast.setAlpha(.78f);
        shelf.addView(coast,-1,-1);
        BaseAdapter adapter = new BaseAdapter() {
            public int getCount() { return shown.size(); }
            public Object getItem(int i) { return names.get(shown.get(i)); }
            public long getItemId(int i) { return shown.get(i); }
            public View getView(int index, View reused, ViewGroup parent) {
                int i = shown.get(index);
                LinearLayout row = (LinearLayout)reused;
                if (row == null) {
                    row = new LinearLayout(owner);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(dp(12), dp(9), dp(10), dp(9));
                    GradientDrawable paper = fill(Color.WHITE, 12);
                    paper.setStroke(dp(1),0xffdfebf5);
                    row.setBackground(paper);
                    place(row, new ShelfMark(owner), dp(36), dp(46), 0, 0, 0);
                    LinearLayout text = new LinearLayout(owner);
                    text.setOrientation(LinearLayout.VERTICAL);
                    TextView top = label("", 16, INK, true);
                    top.setSingleLine();
                    top.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                    text.addView(top);
                    TextView meta = label("", 13, MUTED, false);
                    meta.setSingleLine();
                    meta.setEllipsize(TextUtils.TruncateAt.END);
                    text.addView(meta);
                    place(row, text, 0, -2, 1, 12, 0);
                    if (remove != null) {
                        Button del = button("删除", false, () -> {});
                        del.setFocusable(false);
                        BayDialog.styleButton(del, BayDialog.RED, 0xfffff3f4);
                        place(row, del, -2, dp(44), 0, 8, 0);
                    }
                }
                ((ShelfMark)row.getChildAt(0)).bind(i,search ? names.get(i) : null);
                LinearLayout text = (LinearLayout)row.getChildAt(1);
                ((TextView)text.getChildAt(0)).setText(names.get(i));
                ((TextView)text.getChildAt(1)).setText(descriptions.get(i));
                if (remove != null) {
                    View del = row.getChildAt(2);
                    del.setContentDescription("从本机删除 " + names.get(i));
                    del.setOnClickListener(v -> { if (!busy) remove.select(i); });
                }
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
                    subtitle.setText("本机文件  ·  " + shown.size() + " 个文件");
                }
            });
            place(column, field, -1, dp(46), 0, 0, 10);
        }
        TextView empty = label(search ? "没有匹配的文件，可新建或导入" : "暂无本地仓库", 15, MUTED, false);
        empty.setGravity(Gravity.CENTER);
        empty.setBackgroundColor(0xbfffffff);
        shelf.addView(empty,-1,-1);
        view.setEmptyView(empty);
        shelf.addView(view,-1,-1);
        place(column, shelf, -1, 0, 1, 0, 12);
        column.setFocusableInTouchMode(true);
        column.requestFocus();
    }

    // In-memory configuration handoff only. Do not put a document into an
    // Android state Bundle, hold a reference to the old Activity, or retain
    // dialog contents (especially credentials and unconfirmed operations).
    static final class Place {
        final String id, file, revision, draft, reason;
        final boolean sync;
        final int start, end, y;

        Place(BasicEditor from) {
            id = from.repo;
            reason = from.reason;
            sync = from.screen == 1 && from.git.reviewing();
            EditText view = from.editor;
            file = view == null ? null : from.path;
            revision = from.revision;
            draft = view == null || from.original.contentEquals(view.getText()) ? null : view.getText().toString();
            start = view == null ? 0 : view.getSelectionStart();
            end = view == null ? 0 : view.getSelectionEnd();
            y = view == null ? 0 : view.getScrollY();
        }
    }

    Place retain() {
        // Another configuration change can arrive during the async file read.
        if (restoring != null) return restoring;
        return screen == 0 || repo == null ? null : new Place(this);
    }

    void home() { start(null); }

    void start(Place previous) {
        restoring = previous;
        header(0, "云笺 Workspace", "基础编辑器  ·  本机仓库", button("完整模式", true, owner::retryFullMode));
        String info = reason.isEmpty() ? "" : reason + "\n";
        TextView note = label(info + "可离线编辑和提交。打开仓库后点「Git 同步」拉取或推送代码。", 14, MUTED, false);
        note.setLineSpacing(dp(4), 1);
        note.setPadding(dp(16), dp(12), dp(16), dp(12));
        note.setBackground(fill(0xc4ffffff, 14));
        place(column, note, -1, -2, 0, 0, 10);

        request("repositories", json(), json(), data -> {
            String login = data.optString("login");
            LinearLayout bar = new LinearLayout(owner);
            bar.setGravity(Gravity.CENTER_VERTICAL);
            place(column, bar, -1, dp(50), 0, 0, 12);
            TextView heading = label("我的仓库", 18, INK, true);
            heading.setSingleLine();
            place(bar, heading, 0, -2, 1, 3, 0);
            place(bar, button(login.isEmpty() ? "连接 GitHub" : "GitHub 账号", false,
                    () -> git.account(login)), -2, dp(44), 0, 4, 0);
            place(bar, button("添加仓库", true, () -> git.add(!login.isEmpty())), -2, dp(44), 0, 6, 0);
            JSONArray repos = data.getJSONArray("repositories");
            List<String> ids = new ArrayList<>(), titles = new ArrayList<>(), notes = new ArrayList<>();
            for (int i = 0; i < repos.length(); i++) {
                JSONObject p = repos.getJSONObject(i);
                if (!p.optBoolean("local")) continue;
                ids.add(p.getString("id"));
                titles.add(p.getString("fullName"));
                notes.add((p.optBoolean("offline") ? "本地仓库" : "GitHub 本地副本") + "  ·  " + p.getString("branch"));
            }
            list(titles, notes, false, i -> { repo = ids.get(i); project = titles.get(i); files(); },
                    i -> git.remove(ids.get(i)));
            String version = data.getString("version");
            Button releases = button("云笺 " + version + "  ·  检查更新", false, () -> git.update(version));
            place(column, releases, -1, dp(46), 0, 0, 12);
            if (previous != null && ids.contains(previous.id)) {
                repo = previous.id;
                project = titles.get(ids.indexOf(repo));
                if (previous.file == null) files(previous.sync);
                else open(previous.file, previous);
            } else {
                restoring = null;
                if (data.optJSONObject("download") != null) git.resumeDownload(data.getJSONObject("download"));
            }
        });
    }

    private void files() { files(false); }
    private void files(boolean showGit) {
        request("list", json("repo", repo), json(), result -> {
            List<String> names = new ArrayList<>(), notes = new ArrayList<>();
            JSONArray items = result.getJSONArray("files");
            List<JSONObject> rows = new ArrayList<>();
            for (int i = 0; i < items.length(); i++) {
                JSONObject file = items.getJSONObject(i);
                rows.add(file);
                names.add(file.getString("path"));
                notes.add(description(file));
            }
            header(1, project, "本机文件  ·  " + names.size() + " 个文件",
                    button("Git 同步", false, () -> git.sync(repo)), button("添加文件", true, this::addFile));
            list(names, notes, true, i -> {
                JSONObject row = rows.get(i);
                if (LocalFiles.textKind(row.optString("kind"))) open(names.get(i));
                else preview(row);
            });
            // A completed request may already have committed or pushed.
            // Only reload local status. Never replay the previous action.
            if (showGit) git.sync(repo);
        });
    }

    private static String description(JSONObject file) {
        long n = file.optLong("size");
        String size = n < 1024 ? n + " B" : n < 1048576 ? String.format(Locale.ROOT, "%.1f KiB", n / 1024.0)
                : String.format(Locale.ROOT, "%.1f MiB", n / 1048576.0);
        String kind = file.optString("kind");
        String info = kind.equals("word") ? "Word 文档" : kind.equals("pdf") ? "PDF" : kind.equals("image") ? "图片" :
            kind.equals("oversize") ? "大文本" : kind.equals("binary") ? "原文件" :
            file.optBoolean("writable") ? "可编辑" : "只读";
        return info + "  ·  " + size;
    }

    private void addFile() {
        owner.alert("添加文件")
            .setItems(new String[]{"新建文本文件", "从平板导入文本、图片、PDF 或 Word"}, (d, index) -> {
                if (index == 0) create();
                else owner.nativeFile(repo, null);
            }).setNegativeButton("取消", null).show();
    }

    void imported(String file) {
        tip("已导入 " + file);
        if (screen == 1 && !busy) files();
    }

    private void preview(JSONObject entry) {
        String name = entry.optString("path"), id = repo;
        Button export = button("导出原文件", true, () -> owner.nativeFile(id, name));
        header(2, name, description(entry), export);
        LinearLayout page = column;
        boolean word = entry.optString("kind").equals("word");
        boolean raster = entry.optString("kind").equals("image") &&
                !name.toLowerCase(Locale.ROOT).endsWith(".svg");
        TextView notice = label(word ? "正在读取 Word 文档…" : raster ? "正在打开图片…" :
                name + "\n\n导出原文件后，可使用平板上的其他应用查看副本。",
                16, MUTED, false);
        notice.setGravity(Gravity.CENTER);
        notice.setPadding(dp(20), dp(12), dp(20), dp(12));
        notice.setBackground(fill(Color.WHITE, 16));
        place(page, notice, -1, 0, 1, 0, 12);
        if (word) {
            previewWord(id, name, page, notice);
            return;
        }
        if (!raster) return;
        executor.execute(() -> {
            try {
                Bitmap bitmap = NativeImage.load(desk.files(id).existing(name));
                owner.runOnUiThread(() -> {
                    if (owner.isFinishing() || owner.isDestroyed() || column != page) { bitmap.recycle(); return; }
                    page.removeView(notice);
                    NativeImage image = new NativeImage(owner, bitmap, name);
                    image.setBackground(fill(Color.WHITE, 16));
                    place(page, image, -1, 0, 1, 0, 12);
                    subtitle.setText(description(entry) + "  ·  双击或双指缩放");
                });
            } catch (Exception | LinkageError | OutOfMemoryError e) {
                owner.runOnUiThread(() -> {
                    if (column == page) notice.setText("无法预览这张图片，可导出原文件查看。");
                });
            }
        });
    }

    private void previewWord(String id, String name, LinearLayout page, TextView notice) {
        executor.execute(() -> {
            try {
                JSONObject book = desk.request("word", json("repo", id, "path", name), json());
                NativeWord reader = new NativeWord(book, owner, executor,
                        entry -> DocxReader.image(desk.files(id).wordFile(name), entry));
                owner.runOnUiThread(() -> {
                    if (owner.isFinishing() || owner.isDestroyed() || column != page) return;
                    ListView view = reader.view();
                    view.setBackground(fill(Color.WHITE, 16));
                    page.removeView(notice);
                    place(page, view, -1, 0, 1, 0, 12);
                    subtitle.setText(reader.summary);
                });
            } catch (Exception | LinkageError | OutOfMemoryError e) {
                String reason = e instanceof Problem ? safeError(e) : "无法预览这份 Word 文档。";
                owner.runOnUiThread(() -> {
                    if (column == page && !owner.isFinishing() && !owner.isDestroyed())
                        notice.setText(reason + "\n\n可点「导出原文件」，用其他应用打开副本。");
                });
            }
        });
    }

    private void create() {
        EditText name = new EditText(owner);
        name.setHint("例如  笔记.md");
        name.setSingleLine();
        owner.alert("新建文本文件").setView(name)
            .setNegativeButton("取消", null).setPositiveButton("创建", (d, w) -> {
                String file = name.getText().toString().trim();
                request("create", json("repo", repo), json("path", file, "text", ""), data -> open(file));
            }).show();
    }

    private abstract static class Changes implements TextWatcher {
        public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
        public void onTextChanged(CharSequence s, int start, int before, int count) {}
    }

    private void open(String file) { open(file, null); }
    private void open(String file, Place previous) {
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
            if (previous != null) {
                if (previous.draft != null && !previous.draft.equals(original)) {
                    // Keep optimistic concurrency against the last revision
                    // the author actually saw, even across an in-flight save.
                    revision = previous.revision;
                    editor.setText(previous.draft);
                    if (!writable || !revision.equals(result.getString("version")))
                        tip("文件已更改，请先导出当前草稿");
                }
                int n = editor.length();
                editor.setSelection(Math.max(0,Math.min(previous.start,n)), Math.max(0,Math.min(previous.end,n)));
                EditText restored = editor;
                restored.post(() -> restored.scrollTo(0,previous.y));
            }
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
        else owner.alert("保存修改后返回？").setMessage(path)
            .setPositiveButton("保存后返回", (d, w) -> persist(true))
            .setNeutralButton("放弃修改", (d, w) -> files()).setNegativeButton("取消", null).show();
        return true;
    }
}
