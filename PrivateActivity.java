package com.ashish.gallery;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.*;

/** Locked screen: no screenshots, no recents preview, closes as soon as you leave it. */
public class PrivateActivity extends Activity {
    private List<Vault.Entry> entries = new ArrayList<>();
    private boolean unlocked, open, busy;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        setContentView(new View(this));
        Lock.unlock(this, () -> { unlocked = true; reload(); }, this::finish);
    }

    @Override protected void onStop() {
        super.onStop();
        if (unlocked && !isChangingConfigurations()) finish();
    }

    @Override protected void onDestroy() { super.onDestroy(); Vault.wipeTemp(this); }

    private void reload() {
        new Thread(() -> {
            List<Vault.Entry> l = Vault.list(this);
            runOnUiThread(() -> { entries = l; showGrid(); });
        }).start();
    }

    private void showGrid() {
        open = false;
        Vault.wipeTemp(this);
        LinearLayout root = Ui.column(this);
        root.addView(Ui.button(this, "‹  🔒 Private album (" + entries.size() + ")", -1, v -> finish()));
        TextView note = Ui.text(this, entries.isEmpty()
                ? "Empty. Select photos in the gallery and tap “🔒 Private”."
                : "Stored only inside this app. Restore everything before uninstalling or clearing app data.", 13, 0xFFAAAAAA);
        note.setPadding(24, 12, 24, 12);
        root.addView(note);
        GridView g = new GridView(this);
        g.setNumColumns(3);
        g.setHorizontalSpacing(4);
        g.setVerticalSpacing(4);
        int cell = getResources().getDisplayMetrics().widthPixels / 3;
        g.setAdapter(new BaseAdapter() {
            public int getCount() { return entries.size(); }
            public Object getItem(int i) { return entries.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View old, ViewGroup p) {
                ImageView v = old != null ? (ImageView) old : new ImageView(PrivateActivity.this);
                v.setLayoutParams(new AbsListView.LayoutParams(-1, cell));
                v.setScaleType(ImageView.ScaleType.CENTER_CROP);
                Bitmap b = entries.get(i).bitmap();
                v.setImageBitmap(b);
                return v;
            }
        });
        g.setOnItemClickListener((p, v, i, id) -> view(entries.get(i)));
        root.addView(g, Ui.fill());
        setContentView(root);
    }

    private void view(Vault.Entry e) {
        if (busy) return;
        busy = true;
        boolean video = e.mime.startsWith("video");
        Ui.toast(this, "Decrypting…");
        new Thread(() -> {
            try {
                File temp = null;
                Drawable d = null;
                if (video) {
                    temp = File.createTempFile("private-", ".mp4", getCacheDir());
                    try (OutputStream out = new FileOutputStream(temp)) { Vault.decrypt(this, e.id, out); }
                } else {
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    Vault.decrypt(this, e.id, out);
                    d = ImageDecoder.decodeDrawable(ImageDecoder.createSource(ByteBuffer.wrap(out.toByteArray())), (dec, inf, src) -> {
                        int big = Math.max(inf.getSize().getWidth(), inf.getSize().getHeight());
                        if (big > 4096) dec.setTargetSampleSize((big + 4095) / 4096);
                    });
                }
                File file = temp;
                Drawable picture = d;
                runOnUiThread(() -> { busy = false; if (!isDestroyed()) showOne(e, file, picture); });
            } catch (Exception | OutOfMemoryError ex) {
                runOnUiThread(() -> { busy = false; Ui.toast(this, "Cannot open this file"); });
            }
        }).start();
    }

    private void showOne(Vault.Entry e, File file, Drawable picture) {
        open = true;
        LinearLayout root = Ui.column(this);
        root.addView(Ui.button(this, "‹ Back", -1, v -> showGrid()));
        if (file != null) {
            VideoView v = new VideoView(this);
            MediaController mc = new MediaController(this);
            mc.setAnchorView(v);
            v.setMediaController(mc);
            v.setVideoPath(file.getPath());
            v.start();
            root.addView(v, Ui.fill());
        } else {
            ImageView v = new ImageView(this);
            v.setImageDrawable(picture);
            root.addView(v, Ui.fill());
        }
        LinearLayout bar = Ui.row(this);
        bar.addView(Ui.button(this, "Restore to gallery", -1, v -> {
            if (busy) return;
            busy = true;
            new Thread(() -> {
                boolean ok = true;
                try { Vault.restore(this, e); } catch (Exception ex) { ok = false; }
                boolean done = ok;
                runOnUiThread(() -> { busy = false; Ui.toast(this, done ? "Restored" : "Restore failed; kept in Private"); reload(); });
            }).start();
        }), Ui.weight());
        bar.addView(Ui.button(this, "Delete forever", 0xFFFF6B6B, v -> new AlertDialog.Builder(this)
                .setMessage("Delete permanently? This cannot be undone.")
                .setPositiveButton("Delete", (d, w) -> { Vault.remove(this, e.id); reload(); })
                .setNegativeButton("Cancel", null).show()), Ui.weight());
        root.addView(bar);
        setContentView(root);
    }

    @Override public void onBackPressed() {
        if (open) showGrid(); else super.onBackPressed();
    }
}
