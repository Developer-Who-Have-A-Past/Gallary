package com.ashish.gallery;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;

final class Ui {
    static int dp(Context c, int v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    static void toast(Context c, String s) { Toast.makeText(c, s, Toast.LENGTH_SHORT).show(); }

    static TextView text(Context c, String s, int sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    static TextView button(Context c, String s, int color, View.OnClickListener l) {
        TextView t = text(c, s, 14, color);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(c, 12), dp(c, 10), dp(c, 12), dp(c, 10));
        t.setMinWidth(dp(c, 52));
        t.setOnClickListener(l);
        return t;
    }

    static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setFitsSystemWindows(true);
        return l;
    }

    static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    static HorizontalScrollView scroll(Context c, View child) {
        HorizontalScrollView h = new HorizontalScrollView(c);
        h.setFillViewport(true);
        h.setHorizontalScrollBarEnabled(false);
        h.addView(child);
        return h;
    }

    static GradientDrawable round(Context c, int color, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radius));
        return g;
    }

    static LinearLayout.LayoutParams weight() { return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1); }
    static LinearLayout.LayoutParams spacer() { return new LinearLayout.LayoutParams(0, 1, 1); }

    static void icon(TextView t, int res, int color, int side) {
        android.graphics.drawable.Drawable d = t.getContext().getDrawable(res).mutate();
        d.setTint(color);
        int s = dp(t.getContext(), 24);
        d.setBounds(0, 0, s, s);
        t.setCompoundDrawables(side == 0 ? d : null, side == 1 ? d : null, null, null);
        t.setCompoundDrawablePadding(dp(t.getContext(), side == 0 ? 16 : 2));
    }

    static android.widget.ImageView iconButton(Context c, int res, int color, String label, View.OnClickListener l) {
        android.widget.ImageView v = new android.widget.ImageView(c);
        v.setImageResource(res);
        v.setColorFilter(color);
        v.setContentDescription(label);
        v.setScaleType(android.widget.ImageView.ScaleType.CENTER);
        v.setMinimumWidth(dp(c, 48));
        v.setMinimumHeight(dp(c, 48));
        v.setOnClickListener(l);
        return v;
    }

    static LinearLayout.LayoutParams fill() { return new LinearLayout.LayoutParams(-1, 0, 1); }
}
