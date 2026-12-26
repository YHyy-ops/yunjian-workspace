package io.github.yhyyops.yunjian.smoke;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.os.*;
import android.view.*;
import android.view.inspector.WindowInspector;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.function.Predicate;
import java.util.function.Consumer;
import java.util.zip.*;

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

    // Android may recreate the host for a system theme or resource overlay.
    // Exercise the real lifecycle, including teardown of separately owned dialogs.
    private Activity recreate(Activity activity) {
        ActivityMonitor monitor = addMonitor(activity.getClass().getName(), null, false);
        try {
            runOnMainSync(activity::recreate);
            Activity next = monitor.waitForActivityWithTimeout(90000);
            if (next == null || next == activity || !activity.isDestroyed())
                throw new AssertionError("Activity recreation did not complete");
            return next;
        } finally {
            removeMonitor(monitor);
        }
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

    private static void part(ZipOutputStream zip, String name, String xml) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(xml.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private static File wordFixture(File tree) throws IOException {
        File file = new File(tree, "阅读示例.docx");
        if (!file.createNewFile()) throw new AssertionError("Expected a new Word document");
        String office = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
        String rel = "http://schemas.openxmlformats.org/package/2006/relationships";
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(file))) {
            part(zip, "[Content_Types].xml", "<Types xmlns='http://schemas.openxmlformats.org/package/2006/content-types'>"
                    + "<Default Extension='rels' ContentType='application/vnd.openxmlformats-package.relationships+xml'/>"
                    + "<Default Extension='png' ContentType='image/png'/><Override PartName='/word/document.xml' "
                    + "ContentType='application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml'/></Types>");
            part(zip, "_rels/.rels", "<Relationships xmlns='" + rel + "'><Relationship Id='main' Type='"
                    + office + "/officeDocument' Target='word/document.xml'/></Relationships>");
            part(zip, "word/_rels/document.xml.rels", "<Relationships xmlns='" + rel + "'><Relationship Id='img' Type='"
                    + office + "/image' Target='media/sample.png'/></Relationships>");
            part(zip, "word/document.xml", "<w:document xmlns:w='http://schemas.openxmlformats.org/wordprocessingml/2006/main'"
                    + " xmlns:r='" + office + "' xmlns:a='http://schemas.openxmlformats.org/drawingml/2006/main'>"
                    + "<w:body><w:p><w:pPr><w:outlineLvl w:val='0'/></w:pPr><w:r><w:t>阅读示例</w:t></w:r></w:p>"
                    + "<w:p><w:r><w:rPr><w:b/></w:rPr><w:t>平板离线阅读</w:t></w:r></w:p>"
                    + "<w:tbl><w:tr><w:tc><w:p><w:r><w:t>表格内容</w:t></w:r></w:p></w:tc></w:tr></w:tbl>"
                    + "<w:p><w:r><w:drawing><a:blip r:embed='img'/></w:drawing></w:r></w:p></w:body></w:document>");
            zip.putNextEntry(new ZipEntry("word/media/sample.png"));
            Files.copy(new File(tree, "sample.png").toPath(), zip);
            zip.closeEntry();
        }
        return file;
    }

    private void readWord(File tree) throws IOException {
        File word = wordFixture(tree);
        byte[] before = Files.readAllBytes(word.toPath());
        click("随手记");
        click(word.getName());
        expect("Word  ·  只读预览");
        expect("导出原文件");
        act("selectable Word text", v -> v instanceof TextView && !(v instanceof EditText)
                && ((TextView)v).isTextSelectable() && text(v).contains("平板离线阅读"), v -> {});
        expect("表格内容");
        act("embedded Word picture", v -> v instanceof ImageView && ((ImageView)v).getDrawable() != null, v -> {});
        runOnMainSync(() -> {
            for (View window : WindowInspector.getGlobalWindowViews())
                if (find(window, v -> v instanceof EditText || text(v).equals("保存")) != null)
                    throw new AssertionError("Word preview must be read only");
        });
        click("返回");
        expect("本机文件  ·  4 个文件");
        if (!Arrays.equals(before, Files.readAllBytes(word.toPath())))
            throw new AssertionError("Word preview changed the source file");
        click("返回");
        expect("我的仓库");
        progress("read a Word document, table and picture offline without changing the original");
    }

    private void browseLongList(File tree) throws IOException {
        // Force the native shelf to reuse rows, then select by path. The
        // filtered adapter index must never open a different document.
        File folder = new File(tree, "海风手札");
        if (!folder.mkdir()) throw new AssertionError("Expected a new fixture folder");
        for (int i=0; i<36; i++) {
            File file = new File(folder, "沿海散步-" + i + (i%2 == 0 ? ".md" : ".txt"));
            Files.write(file.toPath(), ("海风手札 · 第 " + i + " 篇").getBytes(StandardCharsets.UTF_8));
        }
        click("随手记");
        act("long file list", v -> v instanceof ListView && ((ListView)v).getCount() >= 36,
            v -> ((ListView)v).setSelection(((ListView)v).getCount()-1));
        act("scrolled to last row", v -> v instanceof ListView && ((ListView)v).getFirstVisiblePosition() > 0
            && ((ListView)v).getLastVisiblePosition() == ((ListView)v).getCount()-1, v -> {});
        fill("按文件名或路径筛选", "手札/沿海散步-16.");
        act("one matching path", v -> v instanceof ListView && ((ListView)v).getCount() == 1, v -> {});
        click("海风手札/沿海散步-16.md");
        expect("海风手札 · 第 16 篇");
        click("返回");
        act("full list after navigation", v -> v instanceof ListView && ((ListView)v).getCount() >= 36, v -> {});
        click("返回");
        expect("随手记");
        progress("scrolled recycled rows and opened the correct file by Chinese path");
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
            Activity host = startActivitySync(new Intent(Intent.ACTION_MAIN).setClassName(context.getPackageName(),
                "io.github.yhyyops.yunjian.MainActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            expect("上次完整模式启动中断");
            expect("随手记");
            if (!marker.isFile()) throw new AssertionError("Recovery must not erase the startup marker");
            progress("recovered from an interrupted start without creating a WebView");
            click("连接 GitHub");
            expect("输入访问令牌");
            act("secure token input", v -> v instanceof EditText, v -> {
                EditText field = (EditText)v;
                WindowManager.LayoutParams w = (WindowManager.LayoutParams)v.getRootView().getLayoutParams();
                if ((w.flags & WindowManager.LayoutParams.FLAG_SECURE) == 0 ||
                    (field.getInputType() & android.text.InputType.TYPE_MASK_VARIATION)
                        != android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                    field.isSaveEnabled() || field.isImportantForAutofill())
                    throw new AssertionError("Token input not protected");
            });
            click("验证并连接");
            expect("请粘贴访问令牌");
            fill("github_pat_…", "invalid");
            click("验证并连接");
            expect("请输入 GitHub 个人访问令牌");
            act("cleared token", v -> v instanceof EditText && text(v).isEmpty(), v -> {});
            click("取消");
            expect("随手记");
            progress("secure native GitHub input, local validation, clearing and cancellation");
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
            act("set caret", v -> v instanceof EditText && text(v).contains("Native smoke test"),
                v -> ((EditText)v).setSelection(3, 7));
            host = recreate(host);
            expect("有未保存的修改");
            act("restored draft", v -> v instanceof EditText && text(v).contains("Native smoke test"), v -> {
                EditText field = (EditText)v;
                if (field.getSelectionStart() != 3 || field.getSelectionEnd() != 7)
                    throw new AssertionError("Editor selection lost on recreation");
            });
            progress("restored unsaved text and selection across Activity recreation");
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
            expect("最近提交");
            recreate(host);
            click("最近提交");
            expect("本机界面测试");
            progress("diff, selective commit and restored Git history after Activity recreation");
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
            readWord(tree);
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
            browseLongList(tree);
            result.putString("result", "NATIVE_UI_PASS");
            finish(Activity.RESULT_OK, result);
        } catch (Throwable failure) {
            result.putString("failure", failure.toString());
            finish(Activity.RESULT_CANCELED, result);
        }
    }
}
