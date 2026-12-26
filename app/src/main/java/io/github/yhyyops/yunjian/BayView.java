package io.github.yhyyops.yunjian;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.view.View;
import android.view.animation.LinearInterpolator;

/** Small vector landscape drawn locally, before the first WebView frame. In a
 * dialog it becomes a quiet strip of the same coast, behind the heading. */
final class BayView extends View {
    private final boolean intro;
    private final float density;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Path[] pages = new Path[4];
    private final RectF box = new RectF();
    private Shader sky, water, haze;
    private float progress = 1f, horizon;
    private ValueAnimator animator;

    static boolean motion(Context context) {
        return ValueAnimator.areAnimatorsEnabled()
            && context.getSharedPreferences("appearance", Context.MODE_PRIVATE).getBoolean("motion", true);
    }

    BayView(Context context, boolean intro) {
        super(context);
        this.intro = intro;
        density = getResources().getDisplayMetrics().density;
        if (!intro) setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        else {
            setContentDescription("云笺，正在打开书架");
            for (int i = 0; i < pages.length; ++i) pages[i] = new Path();
            Path p = pages[0];
            p.moveTo(4.3f,14.6f); p.lineTo(12.1f,18.9f); p.lineTo(20,14.5f);
            p.lineTo(17.7f,19.7f); p.lineTo(12.1f,22.9f); p.lineTo(6.4f,19.7f); p.close();
            p = pages[1];
            p.moveTo(1,8); p.lineTo(10.5f,13.4f); p.quadTo(11.9f,14.2f,13.3f,13.4f);
            p.lineTo(23,7.9f); p.lineTo(20,14.5f); p.lineTo(12.1f,18.9f); p.lineTo(4.3f,14.6f); p.close();
            p = pages[2];
            p.moveTo(1,8); p.lineTo(9.1f,3.3f); p.quadTo(12,1.7f,14.2f,3);
            p.lineTo(22.9f,7.9f); p.lineTo(12.2f,14.2f); p.close();
            p = pages[3];
            p.moveTo(1,8); p.lineTo(11.9f,9.9f); p.lineTo(22.9f,7.9f); p.lineTo(12,14.1f); p.close();
            if (motion(context)) progress = 0;
        }
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (intro && progress == 0) {
            animator = ValueAnimator.ofFloat(0,1);
            animator.setDuration(780);
            animator.setInterpolator(new LinearInterpolator());
            animator.addUpdateListener(a -> { progress = (float)a.getAnimatedValue(); invalidate(); });
            animator.start();
        }
    }

    @Override protected void onDetachedFromWindow() {
        if (animator != null) animator.cancel();
        super.onDetachedFromWindow();
    }

    private float ease(float start, float end) {
        float t = Math.max(0, Math.min(1, (progress-start)/(end-start)));
        return t*t*(3-2*t);
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        horizon = h * (intro ? .73f : .63f);
        sky = new LinearGradient(0,0,0,horizon,new int[]{0xffdef0ff,0xfff6fbff,0xffe5f3ff},
            new float[]{0,.55f,1},Shader.TileMode.CLAMP);
        water = new LinearGradient(0,horizon,0,h,new int[]{0xffbde4f6,0xffd6effb,0xfff7fbff},
            new float[]{0,.55f,1},Shader.TileMode.CLAMP);
        haze = new LinearGradient(w*.24f,0,w*.80f,0,0xfff6faff,0x00f6faff,Shader.TileMode.CLAMP);
    }

    private void color(int c) { paint.setColor(c); }
    private void land(Canvas c, float w, float h, int shade, float offset) {
        color(shade);
        path.rewind();
        path.moveTo(0,offset);
        path.lineTo(0,-h);
        path.lineTo(w*.13f,-h*.88f);
        path.lineTo(w*.26f,-h*.86f);
        path.lineTo(w*.47f,-h*.55f);
        path.lineTo(w*.59f,-h*.50f);
        path.lineTo(w*.77f,-h*.21f);
        path.lineTo(w,offset);
        path.close();
        c.drawPath(path,paint);
    }

    private void bird(Canvas c, float x, float y, float s) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(s*.11f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        color(0x87517fa6);
        path.rewind();
        path.moveTo(x-s,y-s*.25f);
        path.quadTo(x-s*.33f,y-s*.28f,x,y+s*.18f);
        path.quadTo(x+s*.28f,y-s*.44f,x+s,y-s*.57f);
        c.drawPath(path,paint);
        paint.setStyle(Paint.Style.FILL);
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), coast = h-horizon;
        paint.setShader(sky);
        c.drawRect(0,0,w,horizon,paint);
        paint.setShader(water);
        c.drawRect(0,horizon,w,h,paint);
        paint.setShader(null);
        float m = Math.min(coast*.78f,w*.34f);
        float dock = ease(0,1);
        c.save();
        c.translate(0,horizon);
        for (int side=0;side<2;side++) {
            c.save();
            if (side==1) { c.translate(w,0); c.scale(-1,1); }
            float peak = m*(side==0?1f:.87f);
            // Banks move slightly at different rates while the mark settles.
            c.translate(-w*.015f*(1-dock),0);
            land(c,w*.54f,peak*.71f,0xffc6e1f5,0);
            land(c,w*.44f,peak*.48f,0xffabcfe7,coast*.08f);
            land(c,w*(side==0?.32f:.265f),peak*.27f,0xff91bed9,coast*.145f);
            land(c,w*.16f,peak*.125f,0xff81b2cd,coast*.20f);
            c.restore();
        }
        paint.setStrokeWidth(Math.max(1,coast*.009f));
        paint.setStrokeCap(Paint.Cap.ROUND);
        for(int i=0;i<49;i++) {
            float x=w*((i*79)%103)/103 + m*.065f*dock;
            float y=coast*(.04f+((i*13)%41)*.02f);
            color(0xafffffff);
            c.drawLine(x,y,x+w*(.013f+(i%4)*.007f),y,paint);
        }
        float x=w*(intro?.52f:.755f)+m*.15f*dock;
        float y=coast*.19f;
        c.save();
        float s=Math.min(coast*.49f,52*density);
        c.translate(x,y);
        c.scale(s,s);
        color(0xffffffff);
        path.rewind(); path.moveTo(-.04f,-1); path.lineTo(-.04f,-.12f); path.lineTo(-.49f,-.12f); path.close();
        c.drawPath(path,paint);
        color(0xfffff4d1);
        path.rewind(); path.moveTo(.04f,-.79f); path.lineTo(.04f,-.12f); path.lineTo(.36f,-.12f); path.close();
        c.drawPath(path,paint);
        color(0xff5786a7);
        path.rewind(); path.moveTo(-.6f,-.05f); path.lineTo(.51f,-.05f); path.lineTo(.29f,.07f); path.lineTo(-.39f,.07f); path.close();
        c.drawPath(path,paint);
        c.restore();
        bird(c,x-m*.46f,-m*.53f,m*.063f);
        bird(c,x-m*.24f,-m*.66f,m*.043f);
        c.restore();
        if (!intro) {
            paint.setShader(haze);
            c.drawRect(0,0,w,h,paint);
            paint.setShader(null);
            return;
        }
        float unit=Math.min(1f,Math.min(w/(272*density),h/(410*density)))*density;
        c.save();
        c.translate(w*.5f,h*.37f);
        c.scale(unit,unit);
        c.save();
        c.scale(3.3f,3.3f);
        c.translate(-12,-18);
        for (int i=0;i<4;i++){
            int layer=Math.min(2,i);
            float t = ease(layer*.135f,.51f+layer*.135f);
            color(i==0?0xffabcdfd:i==1?0xff6b9ff4:i==2?0xff235be5:0xff759ffe);
            paint.setAlpha(Math.round(255*(.36f+.64f*t)));
            c.save();
            c.translate(0,-(1-t)*(2+layer*2.3f));
            c.drawPath(pages[i],paint);
            c.restore();
        }
        c.restore();
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        paint.setTextSize(29);
        color(0xff142643);
        float enter=ease(.12f,.80f);
        paint.setAlpha(Math.round(255*(.35f+.65f*enter)));
        c.drawText("云笺",0,57+(1-enter)*6,paint);
        paint.setTextSize(12);
        paint.setLetterSpacing(.20f);
        paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        color(0xff4c6b93);
        paint.setAlpha(Math.round(255*enter));
        c.drawText("WORKSPACE",0,81+(1-enter)*8,paint);
        paint.setLetterSpacing(0);
        c.restore();
        color(0xff235be5);
        box.set(w*.5f-18*unit,h*.37f+100*unit,w*.5f+18*unit,h*.37f+102.5f*unit);
        box.inset((1-enter)*18*unit,0);
        c.drawRoundRect(box,2*unit,2*unit,paint);
    }
}
