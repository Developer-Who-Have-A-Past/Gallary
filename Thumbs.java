package com.ashish.gallery;

import android.content.Context;
import android.graphics.Bitmap;
import android.util.LruCache;
import android.util.Size;
import android.widget.ImageView;
import java.util.concurrent.*;

final class Thumbs {
    private static final ExecutorService POOL = Executors.newFixedThreadPool(4);
    private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>((int) (Runtime.getRuntime().maxMemory() / 8 / 1024)) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount() / 1024; }
    };

    static void into(ImageView v, Media m) {
        String key = m.uri() + "@" + m.size;
        v.setTag(key);
        Bitmap hit = CACHE.get(key);
        v.setImageBitmap(hit);
        if (hit != null) return;
        Context c = v.getContext().getApplicationContext();
        POOL.execute(() -> {
            if (!key.equals(v.getTag())) return; // row was recycled
            try {
                Bitmap b = c.getContentResolver().loadThumbnail(m.uri(), new Size(320, 320), null);
                CACHE.put(key, b);
                v.post(() -> { if (key.equals(v.getTag())) v.setImageBitmap(b); });
            } catch (Exception ignored) { }
        });
    }
}
