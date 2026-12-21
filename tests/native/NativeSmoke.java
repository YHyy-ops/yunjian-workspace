package io.github.yhyyops.yunjian.smoke;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.os.*;
import android.view.*;
import android.view.inspector.WindowInspector;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.function.Predicate;
import java.util.function.Consumer;

/** Uses the real views of a freshly installed debug build. Not packaged in the application. */
public final class NativeSmoke extends Instrumentation {
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }

    private void progress(String name) {
        Bundle b = new Bundle();
        b.putString("step", name);
        sendStatus(1, b);
    }

    private static View find(View v, Predicate<View> match) {
        if (!v.isShown()) return null;
        if (match.test(v)) return v;
        if (v instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)v;
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = find(group.getChildAt(i), match);
                if (child != null) return child;
            }
        }
        return null;
    }

    private void act(String label, Predicate<View> match, Consumer<View> command) {
        long deadline = SystemClock.elapsedRealtime() + 150000;
        boolean[] done = {false};
        while (SystemClock.elapsedRealtime() < deadline) {
            runOnMainSync(() -> {
                List<View> windows = WindowInspector.getGlobalWindowViews();
                for (int i = windows.size() - 1; i >= 0; i--) {
                    View root = windows.get(i);
                    if (root.getWindowVisibility() != View.VISIBLE || !root.isAttachedToWindow()) continue;
                    View v = find(root, match);
                    if (v != null && v.isEnabled()) {
                        command.accept(v);
                        done[0] = true;
                    }
                    break;
                }
            });
            if (done[0]) return;
            SystemClock.sleep(350);
        }
        throw new AssertionError("Timed out waiting for " + label);
    }

    private static String text(View v) {
        return v instanceof TextView ? ((TextView)v).getText().toString() : "";
    }

    private static void press(View v) {
        View item = v;
        while (item.getParent() instanceof View) {
            if (item.getParent() instanceof ListView) {
                ListView list = (ListView)item.getParent();
                int position = list.getPositionForView(item);
                list.performItemClick(item, position, list.getItemIdAtPosition(position));
                return;
            }
            if (item.isClickable()) { item.performClick(); return; }
            item = (View)item.getParent();
        }
        throw new AssertionError("No click target");
    }

    private void click(String value) {
        act(value, v -> value.equals(text(v)) || value.contentEquals(
            v.getContentDescription() == null ? "" : v.getContentDescription()), NativeSmoke::press);
    }
    private void expect(String value) {
        act(value, v -> text(v).contains(value), v -> {});
    }
    private void fill(String hint, String value) {
        act(hint, v -> v instanceof EditText && hint.equals(String.valueOf(((EditText)v).getHint())),
            v -> ((EditText)v).setText(value));
    }

    private File localTree() {
        File[] dirs = new File(getTargetContext().getFilesDir(), "projects").listFiles();
        if (dirs == null || dirs.length != 1) throw new AssertionError("Use an empty debug installation");
        return new File(dirs[0], "tree");
    }

    private void imageFixture(File tree) throws IOException {
        File image = new File(tree, "sample.png");
        if (!image.createNewFile()) throw new AssertionError("Expected new image");
        Bitmap bitmap = Bitmap.createBitmap(120, 90, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(0xff4263df);
        try (FileOutputStream file = new FileOutputStream(image)) {
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, file)) throw new IOException("PNG");
        }
        bitmap.recycle();
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            Context context = getTargetContext();
            if (!context.getPackageName().equals("io.github.yhyyops.yunjian.debug") ||
                    new File(context.getFilesDir(), "projects").exists())
                throw new AssertionError("This test requires a new, empty debug installation");
            // Simulate an abrupt process exit before the HTML editor could acknowledge startup.
            File marker = new File(context.getNoBackupFilesDir(), "web-starting");
            if (!marker.createNewFile()) throw new AssertionError("Use an empty test installation");
            startActivitySync(new Intent(Intent.ACTION_MAIN).setClassName(context.getPackageName(),
                "io.github.yhyyops.yunjian.MainActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            expect("上次完整模式启动中断");
            expect("随手记");
            if (!marker.isFile()) throw new AssertionError("Recovery must not erase the startup marker");
            progress("recovered from an interrupted start without creating a WebView");
            File tree = localTree();
            imageFixture(tree);
            progress("opened the native editor and created a synthetic image");
            click("随手记");
            click("sample.png");
            expect("双击或双指缩放");
            progress("previewed an image");
            click("返回");
            click("README.md");
            act("README editor", v -> v instanceof EditText && text(v).contains("云笺"),
                v -> ((EditText)v).append("\nNative smoke test\n"));
            expect("有未保存的修改");
            click("保存");
            expect("已保存到本机");
            click("返回");
            progress("saved a local edit");
            click("Git 同步");
            click("查看差异");
            click("新增   README.md");
            expect("Native smoke test");
            click("勾选提交");
            click("新增   README.md");
            click("继续");
            fill("填写提交说明", "本机界面测试");
            click("本地提交");
            click("最近提交");
            expect("本机界面测试");
            progress("diff, selective commit and history");
            click("返回");
            expect("1 项改动");
            click("关闭");
            click("添加文件");
            click("新建文本文件");
            fill("例如  笔记.md", "notes.md");
            click("创建");
            expect("已保存到本机");
            click("返回");
            // Before the reload finishes, the old editor's title also reads notes.md.
            expect("本机文件  ·  3 个文件");
            expect("notes.md");
            progress("created a local file");
            click("返回");
            expect("我的仓库");
            click("添加仓库");
            click("新建本地仓库");
            fill("仓库名称", "平板测试");
            click("创建");
            expect("我的仓库");
            expect("平板测试");
            progress("created a file and an offline project");
            click("从本机删除 平板测试");
            expect("删除后无法从 GitHub 恢复");
            click("取消");
            expect("平板测试");
            click("从本机删除 平板测试");
            click("我确认清除本机内容，包括未同步的改动");
            click("从本机删除");
            // The old list is briefly visible between the confirmation closing and the disk work.
            // Wait for the actual directory to disappear and for the UI to render the shorter list.
            act("post-removal list", v -> v instanceof ListView && ((ListView)v).getCount() == 1
                    && tree.getParentFile().getParentFile().listFiles().length == 1, v -> {});
            expect("随手记");
            if (!localTree().equals(tree) || !new File(tree, "notes.md").isFile())
                throw new AssertionError("Removal affected a different project");
            progress("cancelled then confirmed local-only removal, other tree still intact");
            result.putString("result", "NATIVE_UI_PASS");
            finish(Activity.RESULT_OK, result);
        } catch (Throwable failure) {
            result.putString("failure", failure.toString());
            finish(Activity.RESULT_CANCELED, result);
        }
    }
}
