package com.ashish.gallery;

import android.content.Context;
import android.graphics.*;
import android.view.MotionEvent;
import android.view.View;

/** Shows the preview; handles crop handles, drawing and placing text or stickers. */
class EditView extends View {
    static final int NONE = 0, CROP = 1, DRAW = 2, PLACE = 3;
    int mode = NONE;
    Bitmap bitmap;
    RectF crop;                       // live crop, fractions
    float ratio;                      // 0 = free, else width / height in pixels
    int color = Color.RED;
    float brush = 0.012f;
    String stamp;
    float stampSize;
    Runnable beforeChange = () -> { }, afterChange = () -> { };
    java.util.function.Consumer<EditState.Mark> onMark = m -> { };

    private final RectF area = new RectF();
    private EditState.Mark stroke;
    private int handle = -1;
    private float lastX, lastY;

    EditView(Context c) { super(c); }

    @Override protected void onDraw(Canvas c) {
        if (bitmap == null) return;
        float pad = Ui.dp(getContext(), 16);
        float s = Math.min((getWidth() - 2 * pad) / bitmap.getWidth(), (getHeight() - 2 * pad) / bitmap.getHeight());
        float w = bitmap.getWidth() * s, h = bitmap.getHeight() * s;
        area.set((getWidth() - w) / 2, (getHeight() - h) / 2, (getWidth() + w) / 2, (getHeight() + h) / 2);
        c.drawBitmap(bitmap, null, area, new Paint(Paint.FILTER_BITMAP_FLAG));
        if (stroke != null) {
            c.save();
            c.translate(area.left, area.top);
            EditState.draw(c, stroke, (int) area.width(), (int) area.height());
            c.restore();
        }
        if (mode != CROP) return;
        RectF r = screenCrop();
        Paint p = new Paint();
        p.setColor(0x99000000);
        c.drawRect(area.left, area.top, area.right, r.top, p);
        c.drawRect(area.left, r.bottom, area.right, area.bottom, p);
        c.drawRect(area.left, r.top, r.left, r.bottom, p);
        c.drawRect(r.right, r.top, area.right, r.bottom, p);
        p.setColor(Color.WHITE);
        p.setStrokeWidth(2);
        for (int i = 1; i < 3; i++) {
            c.drawLine(r.left + r.width() * i / 3, r.top, r.left + r.width() * i / 3, r.bottom, p);
            c.drawLine(r.left, r.top + r.height() * i / 3, r.right, r.top + r.height() * i / 3, p);
        }
        float d = Ui.dp(getContext(), 7);
        for (int i = 0; i < 4; i++) c.drawCircle((i % 2 == 0) ? r.left : r.right, i < 2 ? r.top : r.bottom, d, p);
    }

    private RectF screenCrop() {
        return new RectF(area.left + crop.left * area.width(), area.top + crop.top * area.height(),
                area.left + crop.right * area.width(), area.top + crop.bottom * area.height());
    }

    private static float clamp(float v, float lo, float hi) { return Math.max(lo, Math.min(hi, v)); }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (bitmap == null || area.width() == 0) return true;
        float x = clamp((e.getX() - area.left) / area.width(), 0, 1), y = clamp((e.getY() - area.top) / area.height(), 0, 1);
        int a = e.getActionMasked();
        if (mode == PLACE && a == MotionEvent.ACTION_DOWN && stamp != null) {
            EditState.Mark m = new EditState.Mark();
            m.text = stamp; m.x = x; m.y = y; m.size = stampSize; m.color = color;
            onMark.accept(m);
        } else if (mode == DRAW) {
            if (a == MotionEvent.ACTION_DOWN) { stroke = new EditState.Mark(); stroke.color = color; stroke.size = brush; }
            if (stroke != null) stroke.points.add(new PointF(x, y));
            if (a == MotionEvent.ACTION_UP && stroke != null) { onMark.accept(stroke); stroke = null; }
            if (a == MotionEvent.ACTION_CANCEL) stroke = null;
            invalidate();
        } else if (mode == CROP) crop(a, x, y);
        return true;
    }

    private void crop(int a, float x, float y) {
        if (a == MotionEvent.ACTION_DOWN) {
            beforeChange.run();
            float near = Ui.dp(getContext(), 32) / area.width();
            handle = -1;
            for (int i = 0; i < 4; i++)
                if (Math.hypot(x - (i % 2 == 0 ? crop.left : crop.right), y - (i < 2 ? crop.top : crop.bottom)) < near) handle = i;
        } else if (a == MotionEvent.ACTION_MOVE) {
            if (handle < 0) {
                float dx = clamp(x - lastX, -crop.left, 1 - crop.right), dy = clamp(y - lastY, -crop.top, 1 - crop.bottom);
                crop.offset(dx, dy);
            } else {
                boolean left = handle % 2 == 0, top = handle < 2;
                float ax = left ? crop.right : crop.left, ay = top ? crop.bottom : crop.top; // opposite corner
                float maxW = left ? ax : 1 - ax, maxH = top ? ay : 1 - ay;
                float w = clamp(left ? ax - x : x - ax, 0.08f, maxW), h = clamp(top ? ay - y : y - ay, 0.08f, maxH);
                if (ratio > 0) {
                    float k = ratio * bitmap.getHeight() / bitmap.getWidth(); // width / height in fractions
                    h = w / k;
                    if (h > maxH) { h = maxH; w = h * k; }
                }
                crop.set(left ? ax - w : ax, top ? ay - h : ay, left ? ax : ax + w, top ? ay : ay + h);
            }
            invalidate();
        } else if (a == MotionEvent.ACTION_UP) afterChange.run();
        lastX = x;
        lastY = y;
    }

    /** Largest centred crop of the chosen shape. */
    void applyRatio() {
        if (ratio <= 0) crop.set(0, 0, 1, 1);
        else {
            float k = ratio * bitmap.getHeight() / bitmap.getWidth();
            float w = Math.min(1, k), h = w / k;
            crop.set((1 - w) / 2, (1 - h) / 2, (1 + w) / 2, (1 + h) / 2);
        }
        invalidate();
    }
}
