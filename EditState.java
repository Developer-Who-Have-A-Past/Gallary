package com.ashish.gallery;

import android.graphics.*;
import java.util.ArrayList;
import java.util.List;

/** Every edit as data. The same render() draws the preview and the saved file; the original is never changed. */
final class EditState {
    static final class Mark {
        String text;                                  // null = brush stroke
        float x, y, size;                             // fractions of the output image
        int color;
        List<PointF> points = new ArrayList<>();
    }

    static final String[] FILTERS = {"None", "Vivid", "Warm", "Cool", "Grayscale", "Sepia", "Fade"};
    int quarter, filter;
    boolean flip;
    float straighten, brightness, contrast, saturation, warmth;
    RectF crop = new RectF(0, 0, 1, 1);
    List<Mark> marks = new ArrayList<>();             // committed marks are never mutated

    EditState copy() {
        EditState s = new EditState();
        s.quarter = quarter; s.filter = filter; s.flip = flip; s.straighten = straighten;
        s.brightness = brightness; s.contrast = contrast; s.saturation = saturation; s.warmth = warmth;
        s.crop = new RectF(crop);
        s.marks = new ArrayList<>(marks);
        return s;
    }

    private Bitmap geometry(Bitmap src) {
        Matrix m = new Matrix();
        if (flip) m.postScale(-1, 1);
        m.postRotate(quarter * 90);
        Bitmap a = Bitmap.createBitmap(src, 0, 0, src.getWidth(), src.getHeight(), m, true);
        if (straighten == 0) return a;
        int w = a.getWidth(), h = a.getHeight();
        double rad = Math.toRadians(Math.abs(straighten));
        float zoom = (float) (Math.cos(rad) + Math.sin(rad) * Math.max((double) w / h, (double) h / w));
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Matrix r = new Matrix();
        r.postRotate(straighten, w / 2f, h / 2f);
        r.postScale(zoom, zoom, w / 2f, h / 2f);
        new Canvas(out).drawBitmap(a, r, new Paint(Paint.FILTER_BITMAP_FLAG));
        return out;
    }

    private ColorMatrix colors() {
        ColorMatrix m = new ColorMatrix();
        m.setSaturation(1 + saturation);
        float c = 1 + contrast, t = 128 * (1 - c) + brightness * 100;
        m.postConcat(new ColorMatrix(new float[]{
                c, 0, 0, 0, t + warmth * 40,
                0, c, 0, 0, t,
                0, 0, c, 0, t - warmth * 40,
                0, 0, 0, 1, 0}));
        ColorMatrix f = new ColorMatrix();
        switch (filter) {
            case 1: f.setSaturation(1.5f); break;
            case 2: f.setScale(1.12f, 1.02f, 0.88f, 1); break;
            case 3: f.setScale(0.9f, 1f, 1.14f, 1); break;
            case 4: f.setSaturation(0); break;
            case 5: f.setSaturation(0); ColorMatrix s = new ColorMatrix(); s.setScale(1.1f, 0.95f, 0.75f, 1); f.postConcat(s); break;
            case 6: f.set(new float[]{.85f, 0, 0, 0, 35, 0, .85f, 0, 0, 35, 0, 0, .85f, 0, 35, 0, 0, 0, 1, 0}); break;
            default: break;
        }
        m.postConcat(f);
        return m;
    }

    Bitmap render(Bitmap src, boolean applyCrop) {
        Bitmap g = geometry(src);
        int x = 0, y = 0, w = g.getWidth(), h = g.getHeight();
        if (applyCrop) {
            x = Math.round(crop.left * w);
            y = Math.round(crop.top * h);
            w = Math.max(1, Math.min(g.getWidth() - x, Math.round(crop.width() * g.getWidth())));
            h = Math.max(1, Math.min(g.getHeight() - y, Math.round(crop.height() * g.getHeight())));
        }
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
        p.setColorFilter(new ColorMatrixColorFilter(colors()));
        c.drawBitmap(g, -x, -y, p);
        if (applyCrop) for (Mark k : marks) draw(c, k, w, h);
        return out;
    }

    static void draw(Canvas c, Mark k, int w, int h) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(k.color);
        if (k.text != null) {
            p.setTextSize(k.size * w);
            p.setTextAlign(Paint.Align.CENTER);
            p.setShadowLayer(k.size * w / 12, 0, 0, 0x99000000);
            c.drawText(k.text, k.x * w, k.y * h, p);
            return;
        }
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(k.size * w);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        Path path = new Path();
        for (int i = 0; i < k.points.size(); i++) {
            PointF q = k.points.get(i);
            if (i == 0) path.moveTo(q.x * w, q.y * h);
            path.lineTo(q.x * w, q.y * h);
        }
        c.drawPath(path, p);
    }
}
