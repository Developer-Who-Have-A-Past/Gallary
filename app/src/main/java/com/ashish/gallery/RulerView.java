package com.ashish.gallery;

import android.content.Context;
import android.graphics.*;
import android.view.MotionEvent;
import android.view.View;

/** Tick-mark dial: drag sideways to change the value. */
class RulerView extends View {
    interface Listener { void start(); void change(int value); }

    private final int min, max;
    private float value, lastX;
    private final Listener listener;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    RulerView(Context c, int min, int max, int value, Listener l) {
        super(c);
        this.min = min;
        this.max = max;
        this.value = value;
        this.listener = l;
    }

    @Override protected void onMeasure(int w, int h) { setMeasuredDimension(MeasureSpec.getSize(w), Ui.dp(getContext(), 52)); }

    @Override protected void onDraw(Canvas c) {
        float mid = getWidth() / 2f, gap = Ui.dp(getContext(), 6), base = getHeight() - Ui.dp(getContext(), 8);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTextSize(Ui.dp(getContext(), 14));
        p.setColor(0xFFF2D35E);
        c.drawText(String.valueOf(Math.round(value)), mid, Ui.dp(getContext(), 16), p);
        for (int v = min; v <= max; v += 2) {
            float x = mid + (v - value) / 2f * gap;
            if (x < 0 || x > getWidth()) continue;
            p.setStrokeWidth(v == 0 ? 5 : 2);
            p.setColor(v == 0 ? 0xFFFFFFFF : 0xFF777777);
            c.drawLine(x, base - Ui.dp(getContext(), v % 10 == 0 ? 16 : 10), x, base, p);
        }
        p.setStrokeWidth(4);
        p.setColor(0xFFF2D35E);
        c.drawLine(mid, base - Ui.dp(getContext(), 22), mid, base + 6, p);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            getParent().requestDisallowInterceptTouchEvent(true);
            lastX = e.getX();
            listener.start();
        } else if (e.getActionMasked() == MotionEvent.ACTION_MOVE) {
            int before = Math.round(value);
            value = Math.max(min, Math.min(max, value - (e.getX() - lastX) / Ui.dp(getContext(), 3)));
            lastX = e.getX();
            if (Math.round(value) != before) listener.change(Math.round(value));
            invalidate();
        }
        return true;
    }
}
