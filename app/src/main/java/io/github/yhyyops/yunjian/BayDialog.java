package io.github.yhyyops.yunjian;

import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.*;

/** The native account sheets also work when WebView is unavailable. */
class BayDialog extends Dialog {
    static final int INK=0xff15243d, SUB=0xff526580, BLUE=0xff225be3, RED=0xffa32c42;
    final MainActivity owner;
    final LinearLayout body;
    final ScrollView scroll;

    BayDialog(MainActivity owner, String kicker, String title) {
        super(owner, android.R.style.Theme_Material_Light_Dialog_NoActionBar);
        this.owner = owner;
        Window w = getWindow();
        w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        w.setDimAmount(.30f);
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        scroll = new ScrollView(owner);
        scroll.setBackground(round(Color.WHITE,22));
        scroll.setClipToOutline(true);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout page = column();
        scroll.addView(page,-1,-2);
        FrameLayout header = new FrameLayout(owner);
        header.addView(new BayView(owner,false),-1,-1);
        LinearLayout labels = column();
        labels.setPadding(dp(22),dp(21),dp(56),dp(21));
        labels.setGravity(Gravity.CENTER_VERTICAL);
        labels.setMinimumHeight(dp(98));
        labels.addView(text(kicker,13,SUB,false));
        TextView heading = text(title,22,INK,true);
        heading.setAccessibilityHeading(true);
        labels.addView(heading);
        header.addView(labels,-1,-2);
        page.addView(header,-1,-2);
        body = column();
        body.setPadding(dp(21),dp(17),dp(21),dp(19));
        page.addView(body,-1,-2);
        setContentView(scroll);
    }

    final int dp(int n) { return Math.round(n * owner.getResources().getDisplayMetrics().density); }

    final LinearLayout column() {
        LinearLayout box = new LinearLayout(owner);
        box.setOrientation(LinearLayout.VERTICAL);
        return box;
    }

    final GradientDrawable round(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    final TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(owner);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setLineSpacing(dp(2),1.05f);
        if (bold) view.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        return view;
    }

    final Button button(String title, int color, int fill, Runnable action) {
        Button button = new Button(owner);
        button.setText(title);
        styleButton(button,color,fill);
        button.setPadding(dp(14),dp(8),dp(14),dp(8));
        button.setMinHeight(dp(46));
        button.setMinWidth(dp(62));
        button.setOnClickListener(v -> action.run());
        return button;
    }

    // Keep the same touch feedback in native dialogs, the slow-start shortcut
    // and the offline editor without creating a dialog just to style a button.
    static void styleButton(Button button, int color, int fill) {
        button.setAllCaps(false);
        button.setTextSize(14);
        button.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        button.setTextColor(color);
        button.setStateListAnimator(null);
        float radius = 26 * button.getResources().getDisplayMetrics().density;
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(radius);
        shape.setColor(fill);
        GradientDrawable mask = new GradientDrawable();
        mask.setCornerRadius(radius);
        mask.setColor(Color.WHITE);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x24225be3),shape,mask));
    }

    final void place(View child, int margin) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1,-2);
        p.topMargin = dp(margin);
        body.addView(child,p);
    }

    final void actions(Button left, Button right) {
        LinearLayout row = new LinearLayout(owner);
        row.setGravity(Gravity.CENTER);
        row.addView(left,new LinearLayout.LayoutParams(0,-2,.78f));
        LinearLayout.LayoutParams next = new LinearLayout.LayoutParams(0,-2,1.32f);
        next.leftMargin = dp(10);
        row.addView(right,next);
        place(row,17);
    }

    final void resize() {
        int width = owner.getResources().getConfiguration().screenWidthDp;
        getWindow().setLayout(dp(Math.min(504,Math.max(232,width-30))),WindowManager.LayoutParams.WRAP_CONTENT);
    }

    @Override protected void onStart() {
        super.onStart();
        owner.own(this);
        resize();
    }
}
