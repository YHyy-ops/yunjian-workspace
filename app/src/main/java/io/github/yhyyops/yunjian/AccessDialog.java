package io.github.yhyyops.yunjian;

import static io.github.yhyyops.yunjian.Support.safeError;

import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/** Tokens enter the native host here. Neither the WebView nor the fallback
 * editor receives the input, even on retry. Both receive only the outcome. */
final class AccessDialog extends BayDialog {
    private final Workbench workbench;
    private final Executor requests;
    private final Consumer<Boolean> reply;
    private final EditText field;
    private final Button paste, create, cancel, verify;
    private final TextView feedback;
    private final String action;
    private boolean busy;

    AccessDialog(MainActivity owner, Workbench desk, Executor requests, Consumer<Boolean> reply) {
        this(owner,desk,requests,reply,desk.hub.session.identity().optString("login"));
    }

    private AccessDialog(MainActivity owner, Workbench desk, Executor requests, Consumer<Boolean> reply, String login) {
        super(owner, login.isEmpty() ? "连接 GitHub" : "GitHub  ·  @"+login,
                login.isEmpty() ? "输入访问令牌" : "更换访问令牌");
        this.workbench = desk;
        this.requests = requests;
        this.reply = reply;
        action = login.isEmpty() ? "验证并连接" : "验证并更换";
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        scroll.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        if (Build.VERSION.SDK_INT >= 30)
            scroll.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS);
        if (!login.isEmpty())
            place(text("验证成功后才会更换本机凭据。若新令牌属于其他账号，云笺将切换到该账号。",14,SUB,false),0);
        TextView label = text("GitHub 个人访问令牌",14,INK,true);
        place(label,login.isEmpty()?0:13);
        LinearLayout input = new LinearLayout(owner);
        input.setGravity(Gravity.CENTER_VERTICAL);
        input.setPadding(dp(4),dp(4),dp(4),dp(4));
        input.setBackground(round(Color.WHITE,14));
        GradientDrawable border = (GradientDrawable)input.getBackground();
        border.setStroke(dp(1),0xffbdcde1);
        field = new EditText(owner);
        field.setId(View.generateViewId());
        label.setLabelFor(field.getId());
        field.setSingleLine(true);
        field.setHint("github_pat_…");
        field.setTextSize(15);
        field.setTextColor(INK);
        field.setHintTextColor(SUB);
        field.setBackground(null);
        field.setMinHeight(dp(48));
        field.setPadding(dp(10),dp(4),dp(4),dp(4));
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(512)});
        field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        field.setSaveEnabled(false);
        field.setOnFocusChangeListener((v, focus) ->
                border.setStroke(dp(focus?2:1),focus ? BLUE : 0xffbdcde1));
        field.setOnEditorActionListener((v,id,event) -> {
            if (id != EditorInfo.IME_ACTION_DONE) return false;
            submit();
            return true;
        });
        input.addView(field,new LinearLayout.LayoutParams(0,-2,1f));
        paste = button("粘贴",BLUE,0xffedf4ff,() -> {
            field.requestFocus();
            field.selectAll();
            if (!field.onTextContextMenuItem(android.R.id.pasteAsPlainText)) error("剪贴板里没有可粘贴的文本");
        });
        input.addView(paste,-2,-2);
        place(input,7);
        feedback = text("",13,RED,false);
        feedback.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        feedback.setVisibility(View.GONE);
        place(feedback,7);
        place(text("使用细粒度令牌，选择需要的仓库。拉取需要 Contents 只读权限，推送需要读写权限。",13,SUB,false),12);
        create = button("在 GitHub 创建令牌 ↗",BLUE,Color.TRANSPARENT,() -> AssetClient.external(owner,Hub.TOKEN_PAGE));
        create.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        create.setPadding(0,0,0,0);
        place(create,0);
        TextView safe = text("由 Android Keystore 加密保存在本机",13,0xff087551,false);
        safe.setBackground(round(0xffecf9f5,11));
        safe.setPadding(dp(12),dp(10),dp(12),dp(10));
        place(safe,2);
        cancel = button("取消",SUB,0xffeff4fb,this::cancel);
        verify = button(action,Color.WHITE,BLUE,this::submit);
        actions(cancel,verify);
        setOnCancelListener(d -> reply.accept(false));
    }

    private void error(String message) {
        feedback.setText(message);
        feedback.setVisibility(View.VISIBLE);
        field.requestFocus();
        if (BayView.motion(owner)) {
            feedback.setAlpha(0);
            feedback.setTranslationY(dp(-4));
            feedback.animate().alpha(1).translationY(0).setDuration(150).start();
        }
    }

    private void loading(boolean value) {
        busy = value;
        setCancelable(!busy);
        setCanceledOnTouchOutside(!busy);
        for (View v : new View[]{field,paste,create,cancel,verify}) v.setEnabled(!busy);
        verify.setText(busy?"正在验证…":action);
        verify.setAlpha(busy?.76f:1f);
    }

    private void submit() {
        if (busy) return;
        String token = field.getText().toString().trim();
        if (token.isEmpty()) { error("请粘贴访问令牌"); return; }
        field.getText().clear();
        feedback.setVisibility(View.GONE);
        loading(true);
        requests.execute(() -> {
            String failure = null;
            try { workbench.connect(token); }
            catch (Exception | LinkageError e) { failure = safeError(e); }
            String problem = failure;
            owner.runOnUiThread(() -> {
                if (!isShowing() || owner.isFinishing() || owner.isDestroyed()) return;
                if (problem == null) {
                    dismiss();
                    reply.accept(true);
                } else {
                    loading(false);
                    error(problem);
                }
            });
        });
    }

    @Override public void dismiss() {
        field.getText().clear();
        super.dismiss();
    }
}
