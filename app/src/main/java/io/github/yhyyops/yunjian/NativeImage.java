package io.github.yhyyops.yunjian;

import static io.github.yhyyops.yunjian.Support.*;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.*;
import android.view.*;
import android.widget.ImageView;
import java.nio.file.Files;
import java.nio.file.Path;

/** Bounded still image preview for Android's built-in decoders. Never interprets SVG or HTML. */
final class NativeImage extends ImageView {
    private final GestureDetector gestures;
    private final ScaleGestureDetector pinch;
    private float factor = 1, x, y;
    private final Matrix transform = new Matrix();

    static Bitmap load(Path file) throws Exception {
        require(Files.size(file) <= LocalFiles.IMPORT_LIMIT, 413, "图片过大，请导出原文件查看");
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(file.toFile()), (decoder, info, source) -> {
            int w = info.getSize().getWidth(), h = info.getSize().getHeight();
            require(w > 0 && h > 0 && w <= 65536 && h <= 65536 && (long)w * h <= 100_000_000L,
                413, "图片尺寸过大，请导出原文件查看");
            double ratio = Math.min(1, Math.min(3200.0 / Math.max(w, h), Math.sqrt(4_000_000.0 / w / h)));
            decoder.setTargetSize(Math.max(1, (int)(w * ratio)), Math.max(1, (int)(h * ratio)));
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
        });
    }

    NativeImage(Context context, Bitmap bitmap, String file) {
        super(context);
        setImageBitmap(bitmap);
        setScaleType(ScaleType.MATRIX);
        setContentDescription(file + "，双击或双指缩放");
        pinch = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector detector) {
                zoom(factor * detector.getScaleFactor(), detector.getFocusX(), detector.getFocusY());
                return true;
            }
        });
        gestures = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onDoubleTap(MotionEvent e) {
                zoom(factor > 1.01f ? 1 : 2.5f, e.getX(), e.getY());
                return true;
            }
            @Override public boolean onScroll(MotionEvent down, MotionEvent event, float dx, float dy) {
                if (!pinch.isInProgress() && event.getPointerCount() == 1) {
                    x -= dx; y -= dy;
                    update();
                }
                return true;
            }
        });
    }

    private void zoom(float next, float focusX, float focusY) {
        next = Math.max(1, Math.min(8, next));
        float dx = focusX - getWidth() / 2f, dy = focusY - getHeight() / 2f;
        x = dx + (x - dx) * next / factor;
        y = dy + (y - dy) * next / factor;
        factor = next;
        update();
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        factor = 1;
        x = y = 0;
        update();
    }

    private void update() {
        if (getDrawable() == null || getWidth() == 0 || getHeight() == 0) return;
        float w = getDrawable().getIntrinsicWidth(), h = getDrawable().getIntrinsicHeight();
        float k = factor * Math.min(getWidth() / w, getHeight() / h);
        float offsetX = (getWidth() - k * w) / 2, offsetY = (getHeight() - k * h) / 2;
        float limitX = Math.max(0, -offsetX), limitY = Math.max(0, -offsetY);
        x = Math.max(-limitX, Math.min(limitX, x));
        y = Math.max(-limitY, Math.min(limitY, y));
        transform.setScale(k, k);
        transform.postTranslate(offsetX + x, offsetY + y);
        setImageMatrix(transform);
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent e) {
        pinch.onTouchEvent(e);
        gestures.onTouchEvent(e);
        return true;
    }
}
