package io.github.yhyyops.yunjian;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import java.util.Locale;
import java.util.regex.Pattern;

/** Tiny cloth bindings and file labels for the WebView-free list. Draw at
 * icon size so even a long repository list needs no decoded cover images. */
final class ShelfMark extends View {
    private static final int[] COLORS = {
        0xff3974cf, 0xff8469cf, 0xffd48a22, 0xffdf6441, 0xff648838, 0xff19898c
    };
    private static final Pattern LABEL = Pattern.compile("[A-Z0-9]{1,4}");
    private static final Pattern IMAGE = Pattern.compile("JPG|JPEG|PNG|WEBP|GIF");
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF card = new RectF(2,1,34,44);
    private int ink;
    private String tag;

    ShelfMark(Context context) {
        super(context);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
    }

    void bind(int index, String file) {
        if (file == null) {
            tag = null;
            ink = COLORS[index % COLORS.length];
        } else {
            int dot = file.lastIndexOf('.');
            String ext = dot > file.lastIndexOf('/') && file.length()-dot <= 5
                ? file.substring(dot+1).toUpperCase(Locale.ROOT) : "";
            tag = LABEL.matcher(ext).matches() ? ext : "•••";
            ink = tag.equals("PDF") ? 0xffb6413d : IMAGE.matcher(tag).matches() ? 0xff08796f : 0xff295ab8;
        }
        invalidate();
    }

    private void color(int value) { paint.setColor(value); }

    @Override protected void onDraw(Canvas c) {
        c.save();
        c.scale(getWidth()/36f,getHeight()/46f);
        if (tag == null) {
            color(0x24275382);
            c.drawRoundRect(2,2,34,46,3,3,paint);
            color(ink);
            c.drawRoundRect(card,3,3,paint);
            color(0xfffdf5d9);
            c.drawCircle(23,13,4,paint);
            color(0x59ffffff);
            path.rewind();
            path.moveTo(2,17); path.lineTo(19,26); path.lineTo(34,20);
            path.lineTo(34,34); path.lineTo(2,34); path.close();
            c.drawPath(path,paint);
            color(0x45f4fcff);
            c.drawRect(2,30,34,40,paint);
            color(0x44072555);
            c.drawRect(5,1,6.4f,44,paint);
            color(0x60ffffff);
            c.drawRect(6.4f,1,7,44,paint);
            color(0xfff3f6fa);
            c.drawRoundRect(5,40,34,43,1.5f,1.5f,paint);
        } else {
            color(ink);
            paint.setAlpha(22);
            c.drawRoundRect(card,5,5,paint);
            color(ink);
            paint.setAlpha(105);
            c.drawRoundRect(9,10,27,12,1,1,paint);
            c.drawRoundRect(9,15,21,17,1,1,paint);
            color(ink);
            paint.setTextSize(tag.length() > 3 ? 9 : 10);
            c.drawText(tag,18,33,paint);
        }
        c.restore();
    }
}
