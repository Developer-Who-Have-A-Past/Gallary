package com.ashish.gallery;

import android.content.Context;
import android.graphics.*;
import android.view.MotionEvent;
import android.view.View;
import java.util.List;

/** Shows the preview and turns touches into crop changes, strokes, moves, taps and lasso shapes. */
class EditView extends View {
    static final int NONE = 0, CROP = 1, BRUSH = 2, ERASE = 3, MOVE = 4, PICK = 5, LASSO = 6;

    interface Listener {
        void cropStart();
        void cropEnd();
        void stroke(EditState.Mark m);
        void erase(float x, float y);
        void pick(float x, float y);
        void lasso(EditState.Mark shape);
        void select(int index);
        void moved(int index, float x, float y);
    }

    int mode = NONE, brushType = EditState.PEN, color = Color.RED, selected = -1;
    Bitmap bitmap;
    RectF crop = new RectF(0, 0, 1, 1);
    float ratio, brush = 0.012f;
    List<EditState.Mark> marks;
    private final Listener listener;
    private final RectF area = new RectF();
    private EditState.Mark stroke;
    private int handle = -1;
    private float lastX, lastY, dx, dy;
    private boolean dragged;

    EditView(Context c, Listener l) { super(c); listener = l; }

    @Override protected void onDraw(Canvas c) {
        if (bitmap == null) return;
        float pad = Ui.dp(getContext(), 14);
        float s = Math.min((getWidth() - 2 * pad) / bitmap.getWidth(), (getHeight() - 2 * pad) / bitmap.getHeight());
        float w = bitmap.getWidth() * s, h = bitmap.getHeight() * s;
        area.set((getWidth() - w) / 2, (getHeight() - h) / 2, (getWidth() + w) / 2, (getHeight() + h) / 2);
        c.drawBitmap(bitmap, null, area, new Paint(Paint.FILTER_BITMAP_FLAG));
        c.save();
        c.translate(area.left, area.top);
        if (stroke != null) EditState.draw(c, stroke, (int) w, (int) h, null);
        if (mode == MOVE && marks != null && selected >= 0 && selected < marks.size()) {
            RectF r = EditState.bounds(marks.get(selected), (int) w, (int) h);
            if (dragged) r.offset(dx * w, dy * h);
            Paint box = new Paint();
            box.setStyle(Paint.Style.STROKE);
            box.setStrokeWidth(3);
            box.setColor(0xFFD9B36C);
            c.drawRect(r, box);
        }
        c.restore();
        if (mode != CROP) return;
        RectF r = new RectF(area.left + crop.left * w, area.top + crop.top * h, area.left + crop.right * w, area.top + crop.bottom * h);
        Paint p = new Paint();
        p.setColor(0x99000000);
        c.drawRect(area.left, area.top, area.right, r.top, p);
        c.drawRect(area.left, r.bottom, area.right, area.bottom, p);
        c.drawRect(area.left, r.top, r.left, r.bottom, p);
        c.drawRect(r.right, r.top, area.right, r.bottom, p);
        p.setColor(0x88FFFFFF);
        p.setStrokeWidth(2);
        for (int i = 1; i < 3; i++) {
            c.drawLine(r.left + r.width() * i / 3, r.top, r.left + r.width() * i / 3, r.bottom, p);
            c.drawLine(r.left, r.top + r.height() * i / 3, r.right, r.top + r.height() * i / 3, p);
        }
        p.setColor(Color.WHITE);
        p.setStrokeWidth(Ui.dp(getContext(), 4));
        float n = Ui.dp(getContext(), 20);
        for (int i = 0; i < 4; i++) {
            float x = i % 2 == 0 ? r.left : r.right, y = i < 2 ? r.top : r.bottom;
            c.drawLine(x, y, x + (i % 2 == 0 ? n : -n), y, p);
            c.drawLine(x, y, x, y + (i < 2 ? n : -n), p);
        }
    }

    private static float clamp(float v, float lo, float hi) { return Math.max(lo, Math.min(hi, v)); }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (bitmap == null || area.width() == 0) return true;
        float x = clamp((e.getX() - area.left) / area.width(), 0, 1), y = clamp((e.getY() - area.top) / area.height(), 0, 1);
        int a = e.getActionMasked();
        boolean down = a == MotionEvent.ACTION_DOWN, up = a == MotionEvent.ACTION_UP;
        if (mode == BRUSH || mode == LASSO) {
            if (down) {
                stroke = new EditState.Mark();
                stroke.type = mode == LASSO ? EditState.PEN : brushType;
                stroke.color = mode == LASSO ? Color.WHITE : color;
                stroke.size = mode == LASSO ? 0.005f : brush;
            }
            if (stroke != null) stroke.points.add(new PointF(x, y));
            if (up && stroke != null) {
                if (mode == LASSO) listener.lasso(stroke); else listener.stroke(stroke);
                stroke = null;
            }
            if (a == MotionEvent.ACTION_CANCEL) stroke = null;
        } else if (mode == ERASE) {
            if (down || a == MotionEvent.ACTION_MOVE) listener.erase(x, y);
        } else if (mode == PICK) {
            if (down) listener.pick(x, y);
        } else if (mode == MOVE) {
            if (down) {
                int hit = -1;
                for (int i = 0; marks != null && i < marks.size(); i++) {
                    EditState.Mark m = marks.get(i);
                    if (m.type < EditState.TEXT) continue;
                    if (EditState.bounds(m, (int) area.width(), (int) area.height()).contains(x * area.width(), y * area.height())) hit = i;
                }
                selected = hit;
                dragged = false;
                lastX = x;
                lastY = y;
                listener.select(hit);
            } else if (selected >= 0 && a == MotionEvent.ACTION_MOVE) {
                dx = x - lastX;
                dy = y - lastY;
                dragged = Math.hypot(dx, dy) > 0.01;
            } else if (up && dragged && selected >= 0) {
                dragged = false;
                listener.moved(selected, dx, dy);
            }
        } else if (mode == CROP) crop(a, x, y);
        invalidate();
        return true;
    }

    private void crop(int a, float x, float y) {
        if (a == MotionEvent.ACTION_DOWN) {
            listener.cropStart();
            float near = Ui.dp(getContext(), 32) / area.width();
            handle = -1;
            for (int i = 0; i < 4; i++)
                if (Math.hypot(x - (i % 2 == 0 ? crop.left : crop.right), y - (i < 2 ? crop.top : crop.bottom)) < near) handle = i;
        } else if (a == MotionEvent.ACTION_MOVE) {
            if (handle < 0) {
                crop.offset(clamp(x - lastX, -crop.left, 1 - crop.right), clamp(y - lastY, -crop.top, 1 - crop.bottom));
            } else {
                boolean left = handle % 2 == 0, top = handle < 2;
                float ax = left ? crop.right : crop.left, ay = top ? crop.bottom : crop.top; // opposite corner
                float maxW = left ? ax : 1 - ax, maxH = top ? ay : 1 - ay;
                float w = clamp(left ? ax - x : x - ax, 0.08f, maxW), h = clamp(top ? ay - y : y - ay, 0.08f, maxH);
                if (ratio > 0) {
                    float k = ratio * bitmap.getHeight() / bitmap.getWidth();
                    h = w / k;
                    if (h > maxH) { h = maxH; w = h * k; }
                }
                crop.set(left ? ax - w : ax, top ? ay - h : ay, left ? ax : ax + w, top ? ay : ay + h);
            }
        } else if (a == MotionEvent.ACTION_UP) listener.cropEnd();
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
