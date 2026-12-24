package com.ashish.gallery;

import android.graphics.*;
import java.util.ArrayList;
import java.util.List;

/** Every edit as data. The same render() draws the preview and the saved file. */
final class EditState {
    static final int PEN = 0, HIGHLIGHT = 1, MOSAIC = 2, HEAL = 3, TEXT = 4, CUTOUT = 5;

    /** Positions and sizes are fractions of the output image. Committed marks are replaced, never changed. */
    static final class Mark {
        int type, color, font, align = 1;
        boolean box;
        String text;
        Bitmap image;
        float x, y, size;
        List<PointF> points = new ArrayList<>();

        Mark copy() {
            Mark m = new Mark();
            m.type = type; m.color = color; m.font = font; m.align = align; m.box = box;
            m.text = text; m.image = image; m.x = x; m.y = y; m.size = size; m.points = points;
            return m;
        }
    }

    static final String[] FILTERS = {"Original", "Vivid", "Crystal", "Soft", "Warm", "Cool", "Grayscale", "Noir", "Sepia", "Fade"};
    static final String[] TOOLS = {"Light balance", "Brightness", "Exposure", "Contrast", "Highlights", "Shadows",
            "Saturation", "Tint", "Temperature", "Sharpness", "Definition"};
    static final int LIGHT = 0, BRIGHT = 1, EXPOSURE = 2, CONTRAST = 3, HIGH = 4, SHADOW = 5, SAT = 6, TINT = 7,
            TEMP = 8, SHARP = 9, DEFINE = 10;

    int quarter, filter;
    boolean flip;
    float straighten, horizontal, vertical, strength = 1, spotHue = -1;
    float[] adjust = new float[TOOLS.length];          // each -1..1
    RectF crop = new RectF(0, 0, 1, 1);
    List<Mark> marks = new ArrayList<>();

    EditState copy() {
        EditState s = new EditState();
        s.quarter = quarter; s.filter = filter; s.flip = flip; s.straighten = straighten;
        s.horizontal = horizontal; s.vertical = vertical; s.strength = strength; s.spotHue = spotHue;
        s.adjust = adjust.clone();
        s.crop = new RectF(crop);
        s.marks = new ArrayList<>(marks);
        return s;
    }

    private Bitmap geometry(Bitmap src) {
        Matrix m = new Matrix();
        if (flip) m.postScale(-1, 1);
        m.postRotate(quarter * 90);
        Bitmap a = Bitmap.createBitmap(src, 0, 0, src.getWidth(), src.getHeight(), m, true);
        if (straighten == 0 && horizontal == 0 && vertical == 0) return a;
        int w = a.getWidth(), h = a.getHeight();
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Matrix t = new Matrix();
        t.setPolyToPoly(new float[]{0, 0, w, 0, w, h, 0, h}, 0, Pix.corners(w, h, horizontal, vertical), 0, 4);
        if (straighten != 0) {
            double rad = Math.toRadians(Math.abs(straighten));
            float zoom = (float) (Math.cos(rad) + Math.sin(rad) * Math.max((double) w / h, (double) h / w));
            t.postRotate(straighten, w / 2f, h / 2f);
            t.postScale(zoom, zoom, w / 2f, h / 2f);
        }
        new Canvas(out).drawBitmap(a, t, new Paint(Paint.FILTER_BITMAP_FLAG));
        return out;
    }

    private static ColorMatrix scale(float r, float g, float b) {
        ColorMatrix m = new ColorMatrix();
        m.setScale(r, g, b, 1);
        return m;
    }

    private static ColorMatrix saturation(float s) {
        ColorMatrix m = new ColorMatrix();
        m.setSaturation(s);
        return m;
    }

    private static ColorMatrix levels(float c, float add) {
        float t = 128 * (1 - c) + add;
        return new ColorMatrix(new float[]{c, 0, 0, 0, t, 0, c, 0, 0, t, 0, 0, c, 0, t, 0, 0, 0, 1, 0});
    }

    private ColorMatrix filterMatrix() {
        ColorMatrix f = new ColorMatrix();
        switch (filter) {
            case 1: f = saturation(1.55f); break;
            case 2: f = saturation(1.25f); f.postConcat(levels(1.18f, 4)); break;
            case 3: f = saturation(0.85f); f.postConcat(levels(0.9f, 18)); break;
            case 4: f = scale(1.14f, 1.03f, 0.86f); break;
            case 5: f = scale(0.88f, 1f, 1.16f); break;
            case 6: f = saturation(0); break;
            case 7: f = saturation(0); f.postConcat(levels(1.4f, -12)); break;
            case 8: f = saturation(0); f.postConcat(scale(1.12f, 0.96f, 0.74f)); break;
            case 9: f = levels(0.82f, 28); break;
            default: break;
        }
        // blend with "no change" by the filter strength
        float[] v = f.getArray().clone(), id = new ColorMatrix().getArray();
        for (int i = 0; i < v.length; i++) v[i] = id[i] + (v[i] - id[i]) * strength;
        return new ColorMatrix(v);
    }

    private ColorMatrix colors() {
        ColorMatrix m = saturation(1 + adjust[SAT]);
        float e = (float) Math.pow(2, adjust[EXPOSURE]);
        m.postConcat(scale(e, e, e));
        m.postConcat(levels(1 + adjust[CONTRAST] * 0.6f, adjust[BRIGHT] * 90));
        float warm = adjust[TEMP] * 0.18f, tint = adjust[TINT] * 0.18f;
        m.postConcat(scale(1 + warm + tint / 2, 1 - tint, 1 - warm + tint / 2));
        m.postConcat(filterMatrix());
        return m;
    }

    /** Effects that need the pixels themselves; works row by row to save memory. */
    private void pixels(Bitmap b) {
        float light = adjust[LIGHT], hi = adjust[HIGH], sh = adjust[SHADOW], sharp = Math.max(0, adjust[SHARP]), def = adjust[DEFINE];
        int w = b.getWidth(), h = b.getHeight();
        if (light != 0 || hi != 0 || sh != 0 || spotHue >= 0) {
            int[] row = new int[w];
            for (int y = 0; y < h; y++) {
                b.getPixels(row, 0, w, 0, y, w, 1);
                if (light != 0 || hi != 0 || sh != 0) Pix.tone(row, light, hi, sh);
                if (spotHue >= 0) Pix.spot(row, spotHue);
                b.setPixels(row, 0, w, 0, y, w, 1);
            }
        }
        if (def != 0) {
            int sw = Math.max(1, w / 16), sht = Math.max(1, h / 16);
            Bitmap small = Bitmap.createScaledBitmap(b, sw, sht, true);
            Bitmap blur = Bitmap.createScaledBitmap(small, w, sht, true); // widen now, pick rows later
            int[] row = new int[w], soft = new int[w];
            for (int y = 0; y < h; y++) {
                b.getPixels(row, 0, w, 0, y, w, 1);
                blur.getPixels(soft, 0, w, 0, Math.min(sht - 1, y * sht / h), w, 1);
                for (int x = 0; x < w; x++) row[x] = Pix.define(row[x], Pix.luma(soft[x]), def * 0.7f);
                b.setPixels(row, 0, w, 0, y, w, 1);
            }
        }
        if (sharp > 0) {
            int[] up = new int[w], cur = new int[w], down = new int[w], out = new int[w];
            b.getPixels(cur, 0, w, 0, 0, w, 1);
            System.arraycopy(cur, 0, up, 0, w);
            for (int y = 0; y < h; y++) {
                b.getPixels(down, 0, w, 0, Math.min(h - 1, y + 1), w, 1);
                Pix.sharpen(up, cur, down, out, sharp * 0.6f);
                b.setPixels(out, 0, w, 0, y, w, 1);
                int[] t = up; up = cur; cur = down; down = t;
            }
        }
    }

    private static Path path(Mark k, float w, float h) {
        Path p = new Path();
        for (int i = 0; i < k.points.size(); i++) {
            PointF q = k.points.get(i);
            if (i == 0) p.moveTo(q.x * w, q.y * h);
            p.lineTo(q.x * w, q.y * h);
        }
        return p;
    }

    private static Paint brush(float width) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(width);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        return p;
    }

    /** Spot remover: inpaint only the area under the stroke, at a reduced size. */
    private static void heal(Bitmap out, Mark k) {
        int w = out.getWidth(), h = out.getHeight();
        Path path = path(k, w, h);
        RectF r = new RectF();
        path.computeBounds(r, true);
        float pad = k.size * w * 1.5f;
        r.inset(-pad, -pad);
        if (!r.intersect(0, 0, w, h)) return;
        Rect area = new Rect((int) r.left, (int) r.top, (int) Math.ceil(r.right), (int) Math.ceil(r.bottom));
        float s = Math.min(1f, 200f / Math.max(area.width(), area.height()));
        int sw = Math.max(3, Math.round(area.width() * s)), sh = Math.max(3, Math.round(area.height() * s));
        Bitmap part = Bitmap.createScaledBitmap(Bitmap.createBitmap(out, area.left, area.top, area.width(), area.height()), sw, sh, true);
        Bitmap mask = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888);
        Canvas mc = new Canvas(mask);
        mc.scale((float) sw / area.width(), (float) sh / area.height());
        mc.translate(-area.left, -area.top);
        mc.drawPath(path, brush(k.size * w));
        int[] px = new int[sw * sh], mk = new int[sw * sh];
        part.getPixels(px, 0, sw, 0, 0, sw, sh);
        mask.getPixels(mk, 0, sw, 0, 0, sw, sh);
        boolean[] hole = new boolean[sw * sh];
        for (int i = 0; i < hole.length; i++) hole[i] = (mk[i] >>> 24) > 20;
        Pix.inpaint(px, hole, sw, sh);
        for (int i = 0; i < px.length; i++) if (!hole[i]) px[i] = 0; // paste back only the filled pixels
        Bitmap patch = Bitmap.createBitmap(px, sw, sh, Bitmap.Config.ARGB_8888);
        new Canvas(out).drawBitmap(patch, null, area, new Paint(Paint.FILTER_BITMAP_FLAG));
    }

    static Paint textPaint(Mark k, int w) {
        Typeface[] faces = {Typeface.DEFAULT, Typeface.DEFAULT_BOLD, Typeface.create(Typeface.SERIF, Typeface.NORMAL),
                Typeface.create(Typeface.SERIF, Typeface.ITALIC), Typeface.MONOSPACE, Typeface.create("cursive", Typeface.NORMAL)};
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTypeface(faces[k.font % faces.length]);
        p.setTextSize(k.size * w);
        p.setColor(k.color | 0xFF000000);
        return p;
    }

    /** Bounds of a text, sticker or cut-out, in output pixels. */
    static RectF bounds(Mark k, int w, int h) {
        if (k.type == CUTOUT) {
            float bw = k.size * w, bh = bw * k.image.getHeight() / k.image.getWidth();
            return new RectF(k.x * w - bw / 2, k.y * h - bh / 2, k.x * w + bw / 2, k.y * h + bh / 2);
        }
        Paint p = textPaint(k, w);
        String[] lines = k.text.split("\n");
        float wide = 0, line = p.getFontSpacing();
        for (String s : lines) wide = Math.max(wide, p.measureText(s));
        float tall = line * lines.length;
        return new RectF(k.x * w - wide / 2, k.y * h - tall / 2, k.x * w + wide / 2, k.y * h + tall / 2);
    }

    static void draw(Canvas c, Mark k, int w, int h, Bitmap mosaic) {
        if (k.type == CUTOUT) {
            c.drawBitmap(k.image, null, bounds(k, w, h), new Paint(Paint.FILTER_BITMAP_FLAG));
        } else if (k.type == TEXT) {
            Paint p = textPaint(k, w);
            RectF r = bounds(k, w, h);
            if (k.box) {
                Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
                bg.setColor(Pix.luma(k.color) > 140 ? 0xCC000000 : 0xCCFFFFFF);
                float pad = k.size * w * 0.25f;
                c.drawRoundRect(r.left - pad, r.top - pad / 2, r.right + pad, r.bottom + pad / 2, pad, pad, bg);
            }
            float y = r.top - p.ascent();
            for (String s : k.text.split("\n")) {
                float free = r.width() - p.measureText(s);
                c.drawText(s, r.left + free * k.align / 2f, y, p);
                y += p.getFontSpacing();
            }
        } else {
            Paint p = brush(k.size * w);
            p.setColor(k.color);
            if (k.type == HIGHLIGHT) p.setColor((k.color & 0x00FFFFFF) | 0x66000000);
            if (k.type == HEAL) p.setColor(0x80FFFFFF); // only seen while the finger is down
            if (k.type == MOSAIC) {
                if (mosaic != null) p.setShader(new BitmapShader(mosaic, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
                else p.setColor(0x80888888);
            }
            c.drawPath(path(k, w, h), p);
        }
    }

    static Bitmap pixelate(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight(), block = Math.max(4, Math.max(w, h) / 60);
        Bitmap small = Bitmap.createScaledBitmap(b, Math.max(1, w / block), Math.max(1, h / block), true);
        return Bitmap.createScaledBitmap(small, w, h, false);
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
        g = null;
        pixels(out);
        if (!applyCrop) return out;
        for (Mark k : marks) if (k.type == HEAL) heal(out, k);
        Bitmap mosaic = null;
        for (Mark k : marks) if (k.type == MOSAIC) { mosaic = pixelate(out); break; }
        for (Mark k : marks) if (k.type != HEAL) draw(c, k, w, h, mosaic);
        return out;
    }
}
