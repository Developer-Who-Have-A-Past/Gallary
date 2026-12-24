package com.ashish.gallery;

/** Plain pixel maths (no Android classes) so it can be tested on any computer. Pixels are ARGB ints. */
final class Pix {
    static int clamp(float v) { return v < 0 ? 0 : v > 255 ? 255 : (int) (v + 0.5f); }

    static float luma(int p) { return 0.299f * ((p >> 16) & 255) + 0.587f * ((p >> 8) & 255) + 0.114f * (p & 255); }

    private static int shift(int p, float d) {
        return (p & 0xFF000000) | clamp(((p >> 16) & 255) + d) << 16 | clamp(((p >> 8) & 255) + d) << 8 | clamp((p & 255) + d);
    }

    /** light lifts mid-tones; highlights and shadows act on bright and dark areas only. All -1..1. */
    static void tone(int[] row, float light, float highlights, float shadows) {
        for (int i = 0; i < row.length; i++) {
            float l = luma(row[i]) / 255f;
            float d = light * 4 * l * (1 - l) * 50 + highlights * l * l * 70 + shadows * (1 - l) * (1 - l) * 70;
            row[i] = shift(row[i], d);
        }
    }

    /** Keeps colours near the chosen hue (degrees); everything else turns grey. */
    static void spot(int[] row, float hue) {
        for (int i = 0; i < row.length; i++) {
            int p = row[i];
            float h = hue(p), diff = Math.abs(h - hue);
            if (h < 0 || Math.min(diff, 360 - diff) > 28) {
                int g = clamp(luma(p));
                row[i] = (p & 0xFF000000) | g << 16 | g << 8 | g;
            }
        }
    }

    /** -1 when the pixel is too grey to have a meaningful hue. */
    static float hue(int p) {
        int r = (p >> 16) & 255, g = (p >> 8) & 255, b = p & 255;
        int max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b)), c = max - min;
        if (max == 0 || c * 100 < max * 15) return -1;
        float h = max == r ? (g - b) / (float) c : max == g ? 2 + (b - r) / (float) c : 4 + (r - g) / (float) c;
        h *= 60;
        return h < 0 ? h + 360 : h;
    }

    static void sharpen(int[] up, int[] cur, int[] down, int[] out, float amount) {
        for (int x = 0; x < cur.length; x++) {
            int l = cur[Math.max(0, x - 1)], r = cur[Math.min(cur.length - 1, x + 1)], p = cur[x];
            float d = amount * (4 * luma(p) - luma(l) - luma(r) - luma(up[x]) - luma(down[x]));
            out[x] = shift(p, d);
        }
    }

    /** Local contrast: push each pixel away from the blurred brightness around it. */
    static int define(int p, float blurred, float amount) { return shift(p, amount * (luma(p) - blurred)); }

    /** Returns {brightness, contrast} that stretch the 1%..99% range. */
    static float[] auto(int[] px) {
        int[] hist = new int[256];
        for (int p : px) hist[clamp(luma(p))]++;
        int lo = 0, hi = 255, cut = px.length / 100, sum = 0;
        while (lo < 255 && (sum += hist[lo]) <= cut) lo++;
        sum = 0;
        while (hi > 0 && (sum += hist[hi]) <= cut) hi--;
        if (hi - lo < 10) return new float[]{0, 0};
        float contrast = Math.min(0.5f, 235f / (hi - lo) - 1);
        float brightness = Math.max(-0.4f, Math.min(0.4f, (128 - (lo + hi) / 2f) * (1 + contrast) / 100f));
        return new float[]{brightness, Math.max(0, contrast)};
    }

    /** Fills masked pixels from their surroundings. Good for small spots on fairly plain backgrounds. */
    static void inpaint(int[] px, boolean[] mask, int w, int h) {
        boolean[] todo = mask.clone();
        int left = 0;
        for (boolean b : todo) if (b) left++;
        if (left == 0 || left == todo.length) return;
        int[] ring = new int[left], colour = new int[left];
        while (left > 0) { // peel inwards, one ring at a time
            int n = 0;
            for (int i = 0; i < px.length; i++) {
                if (!todo[i]) continue;
                int avg = average(px, todo, w, h, i);
                if (avg != 0) { ring[n] = i; colour[n++] = avg; }
            }
            if (n == 0) break;
            for (int k = 0; k < n; k++) { px[ring[k]] = colour[k]; todo[ring[k]] = false; }
            left -= n;
        }
        for (int pass = 0; pass < 30; pass++) // smooth the seams
            for (int i = 0; i < px.length; i++) if (mask[i]) px[i] = average(px, todo, w, h, i);
    }

    private static int average(int[] px, boolean[] skip, int w, int h, int i) {
        int x = i % w, y = i / w, r = 0, g = 0, b = 0, n = 0;
        for (int dy = -1; dy <= 1; dy++)
            for (int dx = -1; dx <= 1; dx++) {
                int nx = x + dx, ny = y + dy;
                if ((dx == 0 && dy == 0) || nx < 0 || ny < 0 || nx >= w || ny >= h || skip[ny * w + nx]) continue;
                int p = px[ny * w + nx];
                r += (p >> 16) & 255; g += (p >> 8) & 255; b += p & 255; n++;
            }
        return n == 0 ? 0 : 0xFF000000 | (r / n) << 16 | (g / n) << 8 | (b / n);
    }

    /** Destination corners (TL, TR, BR, BL) for horizontal / vertical perspective, -1..1. */
    static float[] corners(float w, float h, float hor, float ver) {
        float a = Math.max(0, ver) * w * 0.15f, b = Math.max(0, -ver) * w * 0.15f;
        float c = Math.max(0, hor) * h * 0.15f, d = Math.max(0, -hor) * h * 0.15f;
        return new float[]{-b, -c,  w + b, -d,  w + a, h + d,  -a, h + c};
    }
}
