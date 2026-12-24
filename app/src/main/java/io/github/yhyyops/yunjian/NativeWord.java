package io.github.yhyyops.yunjian;

import static io.github.yhyyops.yunjian.Support.json;

import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.*;
import android.view.*;
import android.view.textclassifier.TextClassifier;
import android.widget.*;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.concurrent.Executor;
import org.json.*;

/** Native Word reading view. Only visible rows need layouts or decoded pictures. */
final class NativeWord extends BaseAdapter {
    interface ImageReader { byte[] read(String entry) throws Exception; }
    private final MainActivity owner;
    private final Executor worker;
    private final ImageReader images;
    private final ArrayList<JSONObject> rows = new ArrayList<>();
    final String summary;

    // Construct the row model off the UI thread. Split long text before Android measures it.
    NativeWord(JSONObject book, MainActivity activity, Executor worker, ImageReader images) throws JSONException {
        this.owner = activity;
        this.worker = worker;
        this.images = images;
        boolean legacy = "doc".equals(book.optString("format"));
        summary = (legacy ? "旧版 Word  ·  只读正文" : "Word  ·  只读预览")
                + (book.optBoolean("limited") ? "  ·  部分内容" : "");
        JSONArray blocks = book.getJSONArray("blocks");
        for (int i = 0; i < blocks.length(); i++) {
            JSONObject block = blocks.getJSONObject(i);
            JSONArray table = block.optJSONArray("rows");
            if (table != null) {
                for (int n = 0; n < table.length(); n++) {
                    JSONArray cells = table.getJSONArray(n);
                    StringBuilder text = new StringBuilder();
                    for (int c = 0; c < cells.length(); c++) {
                        if (c > 0) text.append("   │   ");
                        text.append(cells.optString(c));
                    }
                    if (cells.length() > 5 || text.length() > 1024) addText(json("text", text.toString()));
                    else if (cells.length() > 0) rows.add(json("cells", cells, "tint", n % 2 == 0));
                }
            } else if (block.has("image")) rows.add(block);
            else addText(block);
        }
        if (rows.isEmpty()) rows.add(json("text", "未找到可阅读的正文，可导出原文件查看。", "note", true));
        else if (book.optBoolean("limited"))
            rows.add(json("text", "部分内容未显示，可导出原文件查看完整文档。", "note", true));
    }

    private void addText(JSONObject block) {
        String text = block.optString("text");
        if (text.length() <= 2048) {
            rows.add(block);
            return;
        }
        for (int start = 0; start < text.length();) {
            int end = Math.min(start + 2048, text.length());
            if (end < text.length() && Character.isHighSurrogate(text.charAt(end - 1))) end--;
            rows.add(json("text", text.substring(start, end)));
            start = end;
        }
    }

    private int dp(int value) { return Math.round(value * owner.getResources().getDisplayMetrics().density); }

    ListView view() {
        ListView list = new ListView(owner) {
            @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
                super.onSizeChanged(w, h, oldw, oldh);
                int inset = Math.max(dp(18), (w - dp(752)) / 2);
                setPadding(inset, dp(14), inset, dp(22));
            }
        };
        list.setSelector(new ColorDrawable(0));
        list.setDivider(null);
        list.setItemsCanFocus(true);
        list.setRecyclerListener(row -> { if (row instanceof Figure) ((Figure)row).release(); });
        list.setAdapter(this);
        return list;
    }

    public int getCount() { return rows.size(); }
    public JSONObject getItem(int i) { return rows.get(i); }
    public long getItemId(int i) { return i; }
    public int getViewTypeCount() { return 3; }
    public int getItemViewType(int i) {
        JSONObject block = getItem(i);
        return block.has("cells") ? 1 : block.has("image") ? 2 : 0;
    }

    private TextView label() {
        TextView v = new TextView(owner);
        v.setSaveEnabled(false);
        v.setTextIsSelectable(true);
        v.setTextClassifier(TextClassifier.NO_OP);
        v.setTextColor(0xff202c44);
        v.setLineSpacing(dp(4), 1.08f);
        v.setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE);
        return v;
    }

    public View getView(int index, View reused, ViewGroup parent) {
        JSONObject block = getItem(index);
        switch (getItemViewType(index)) {
            case 1:
                JSONArray cells = block.optJSONArray("cells");
                LinearLayout row = reused == null ? new LinearLayout(owner) : (LinearLayout)reused;
                row.setBackgroundColor(block.optBoolean("tint") ? 0xffeaf0fc : 0xfff6f8fc);
                while (row.getChildCount() > cells.length()) row.removeViewAt(row.getChildCount() - 1);
                for (int i = 0; i < cells.length(); i++) {
                    if (i == row.getChildCount()) {
                        TextView cell = label();
                        cell.setTextSize(15);
                        cell.setPadding(dp(8), dp(7), dp(8), dp(7));
                        row.addView(cell, new LinearLayout.LayoutParams(0, -2, 1));
                    }
                    ((TextView)row.getChildAt(i)).setText(cells.optString(i));
                }
                return row;
            case 2:
                Figure figure = reused == null ? new Figure() : (Figure)reused;
                figure.bind(block);
                return figure;
            default:
                TextView v = reused == null ? label() : (TextView)reused;
                int level = block.optInt("level");
                boolean note = block.optBoolean("note");
                String align = block.optString("align");
                v.setGravity(align.equals("center") ? Gravity.CENTER : align.equals("right") ? Gravity.RIGHT : Gravity.START);
                v.setAccessibilityHeading(level > 0);
                v.setTypeface(level > 0 ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                v.setTextColor(note ? 0xff53617d : level > 0 ? 0xff18223d : 0xff202c44);
                v.setTextSize(note ? 14 : level == 1 ? 24 : level == 2 ? 21 : level > 0 ? 18 : 17);
                v.setPadding(0, dp(level > 0 ? 14 : 5), 0, dp(6));
                v.setText(styled(block));
                return v;
        }
    }

    private static CharSequence styled(JSONObject block) {
        String text = block.optString("text");
        JSONArray runs = block.optJSONArray("runs");
        if (runs == null || runs.length() > 256) return text;
        SpannableStringBuilder value = new SpannableStringBuilder(text);
        int cursor = 0;
        for (int i = 0; i < runs.length(); i++) {
            JSONObject run = runs.optJSONObject(i);
            if (run == null) continue;
            String part = run.optString("text");
            int start = text.indexOf(part, cursor);
            if (start < 0 || part.isEmpty()) continue;
            cursor = start + part.length();
            int style = (run.optBoolean("bold") ? Typeface.BOLD : 0) | (run.optBoolean("italic") ? Typeface.ITALIC : 0);
            int flags = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;
            if (style != 0) value.setSpan(new StyleSpan(style), start, cursor, flags);
            if (run.optBoolean("underline")) value.setSpan(new UnderlineSpan(), start, cursor, flags);
            String script = run.optString("script");
            if ("super".equals(script) || "sub".equals(script)) {
                value.setSpan(new RelativeSizeSpan(.8f), start, cursor, flags);
                value.setSpan("super".equals(script) ? new SuperscriptSpan() : new SubscriptSpan(), start, cursor, flags);
            }
        }
        return value;
    }

    private final class Figure extends FrameLayout {
        private final TextView notice = label();
        private final ImageView image = new ImageView(owner);
        private volatile JSONObject showing;

        Figure() {
            super(owner);
            setPadding(0, dp(8), 0, dp(8));
            notice.setGravity(Gravity.CENTER);
            notice.setTextSize(14);
            notice.setTextColor(0xff53617d);
            addView(notice, new LayoutParams(-1, -2, Gravity.CENTER));
            image.setAdjustViewBounds(true);
            image.setMaxHeight(dp(520));
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            addView(image, new LayoutParams(-1, -2, Gravity.CENTER));
        }

        void release() {
            showing = null;
            image.setImageDrawable(null);
        }

        void bind(JSONObject row) {
            if (showing == row) return;
            release();
            showing = row;
            notice.setText("正在读取插图…");
            notice.setVisibility(VISIBLE);
            String alt = row.optString("alt");
            image.setContentDescription(alt.isEmpty() ? "文档插图" : alt);
            worker.execute(() -> {
                if (showing != row) return;
                try {
                    byte[] data = images.read(row.optString("image"));
                    if (showing != row) return;
                    Bitmap bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(data)),
                            (decoder, info, source) -> {
                                int w = info.getSize().getWidth(), h = info.getSize().getHeight();
                                double ratio = Math.min(1, Math.min(1280.0 / w, 900.0 / h));
                                decoder.setTargetSize(Math.max(1, (int)(w * ratio)), Math.max(1, (int)(h * ratio)));
                                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                            });
                    owner.runOnUiThread(() -> {
                        if (owner.isDestroyed() || owner.isFinishing() || showing != row || !isAttachedToWindow()) {
                            bitmap.recycle();
                            return;
                        }
                        image.setImageBitmap(bitmap);
                        notice.setVisibility(GONE);
                    });
                } catch (Exception | LinkageError | OutOfMemoryError e) {
                    owner.runOnUiThread(() -> {
                        if (showing == row) notice.setText(alt.isEmpty() ? "插图未显示，可导出原文件查看。" : "插图  ·  " + alt);
                    });
                }
            });
        }
    }
}
