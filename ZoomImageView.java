package com.ashish.gallery;

import android.content.Context;
import android.graphics.Matrix;
import android.graphics.drawable.Drawable;
import android.view.*;
import android.widget.ImageView;

/** Pinch zoom, pan, double-tap, and left/right swipe. */
class ZoomImageView extends ImageView {
    interface Listener { void swipe(int direction); void tap(); }

    private final Matrix m = new Matrix();
    private float scale = 1, fit = 1;
    private final ScaleGestureDetector pinch;
    private final GestureDetector gestures;

    ZoomImageView(Context c, Listener l) {
        super(c);
        setScaleType(ScaleType.MATRIX);
        pinch = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector d) {
                zoom(d.getScaleFactor(), d.getFocusX(), d.getFocusY());
                return true;
            }
        });
        gestures = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onSingleTapConfirmed(MotionEvent e) { l.tap(); return true; }
            @Override public boolean onDoubleTap(MotionEvent e) {
                if (scale > 1.05f) reset(); else zoom(2.5f, e.getX(), e.getY());
                return true;
            }
            @Override public boolean onScroll(MotionEvent a, MotionEvent b, float dx, float dy) {
                if (scale > 1.05f) { m.postTranslate(-dx, -dy); setImageMatrix(m); }
                return true;
            }
            @Override public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
                if (scale <= 1.05f && Math.abs(vx) > Math.abs(vy) && Math.abs(vx) > 800) l.swipe(vx < 0 ? 1 : -1);
                return true;
            }
        });
    }

    private void zoom(float f, float x, float y) {
        float next = Math.max(1, Math.min(6, scale * f));
        m.postScale(next / scale, next / scale, x, y);
        scale = next;
        if (scale == 1) reset(); else setImageMatrix(m);
    }

    void reset() {
        Drawable d = getDrawable();
        scale = 1;
        m.reset();
        if (d != null && getWidth() > 0 && d.getIntrinsicWidth() > 0) {
            fit = Math.min((float) getWidth() / d.getIntrinsicWidth(), (float) getHeight() / d.getIntrinsicHeight());
            m.setScale(fit, fit);
            m.postTranslate((getWidth() - d.getIntrinsicWidth() * fit) / 2, (getHeight() - d.getIntrinsicHeight() * fit) / 2);
        }
        setImageMatrix(m);
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) { reset(); }
    @Override public void setImageDrawable(Drawable d) { super.setImageDrawable(d); if (m != null) reset(); }

    @Override public boolean onTouchEvent(MotionEvent e) {
        pinch.onTouchEvent(e);
        if (!pinch.isInProgress()) gestures.onTouchEvent(e);
        return true;
    }
}
