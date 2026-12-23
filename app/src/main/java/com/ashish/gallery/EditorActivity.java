package com.ashish.gallery;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentValues;
import android.graphics.*;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.widget.*;
import java.io.OutputStream;
import java.util.*;

public class EditorActivity extends Activity {
    private static final int GOLD = 0xFFD9B36C;
    private static final int[] COLORS = {Color.RED, Color.YELLOW, Color.GREEN, Color.CYAN, Color.BLUE, Color.MAGENTA, Color.WHITE, Color.BLACK};
    private Uri uri;
    private Bitmap full, small;
    private EditState state = new EditState();
    private final Deque<EditState> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    private EditState pending;
    private EditView view;
    private LinearLayout panel;
    private String tab = "Crop";
    private boolean saving;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        uri = getIntent().getData();
        LinearLayout root = Ui.column(this);
        LinearLayout top = Ui.row(this);
        top.addView(Ui.button(this, "↶", -1, v -> step(undo, redo)));
        top.addView(Ui.button(this, "↷", -1, v -> step(redo, undo)));
        top.addView(new android.view.View(this), Ui.weight());
        top.addView(Ui.button(this, "Revert", -1, v -> { push(); state = new EditState(); refresh(); }));
        top.addView(Ui.button(this, "Save copy", GOLD, v -> save()));
        root.addView(top);
        view = new EditView(this);
        view.beforeChange = () -> pending = state.copy();
        view.afterChange = () -> {
            if (!view.crop.equals(state.crop)) { remember(pending); state.crop = new RectF(view.crop); }
        };
        view.onMark = m -> { push(); state.marks.add(m); refresh(); };
        root.addView(view, Ui.fill());
        panel = Ui.column(this);
        panel.setFitsSystemWindows(false);
        root.addView(panel);
        LinearLayout tabs = Ui.row(this);
        for (String t : new String[]{"Crop", "Filters", "Adjust", "Draw", "Stickers", "Text"}) {
            TextView btn = Ui.button(this, t, -1, null);
            btn.setOnClickListener(v -> {
                tab = t;
                for (int k = 0; k < tabs.getChildCount(); k++) ((TextView) tabs.getChildAt(k)).setTextColor(-1);
                btn.setTextColor(GOLD);
                view.stamp = null;
                refresh();
            });
            tabs.addView(btn, Ui.weight());
        }
        ((TextView) tabs.getChildAt(0)).setTextColor(GOLD);
        root.addView(Ui.scroll(this, tabs));
        setContentView(root);

        new Thread(() -> {
            try {
                Bitmap bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(getContentResolver(), uri), (d, i, s) -> {
                    d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                    int big = Math.max(i.getSize().getWidth(), i.getSize().getHeight());
                    if (big > 4096) d.setTargetSampleSize((big + 4095) / 4096);
                });
                float k = Math.min(1f, 1280f / Math.max(bmp.getWidth(), bmp.getHeight()));
                Bitmap prev = Bitmap.createScaledBitmap(bmp, Math.round(bmp.getWidth() * k), Math.round(bmp.getHeight() * k), true);
                runOnUiThread(() -> { full = bmp; small = prev; refresh(); });
            } catch (Exception | OutOfMemoryError e) {
                runOnUiThread(() -> { Ui.toast(this, "Cannot edit this image"); finish(); });
            }
        }).start();
    }

    private void remember(EditState s) {
        undo.push(s);
        if (undo.size() > 40) undo.removeLast();
        redo.clear();
    }

    private void push() { remember(state.copy()); }

    private void step(Deque<EditState> from, Deque<EditState> to) {
        if (from.isEmpty()) return;
        to.push(state.copy());
        state = from.pop();
        refresh();
    }

    private void preview() {
        if (small == null) return;
        boolean cropping = tab.equals("Crop");
        view.mode = cropping ? EditView.CROP : tab.equals("Draw") ? EditView.DRAW : view.stamp != null ? EditView.PLACE : EditView.NONE;
        view.crop = new RectF(state.crop);
        view.bitmap = state.render(small, !cropping);
        view.invalidate();
    }

    private LinearLayout strip() {
        LinearLayout r = Ui.row(this);
        panel.addView(Ui.scroll(this, r));
        return r;
    }

    private void refresh() {
        preview();
        panel.removeAllViews();
        if (small == null) return;
        if (tab.equals("Crop")) {
            LinearLayout r = strip();
            r.addView(Ui.button(this, "⇋ Flip", -1, v -> { push(); state.flip = !state.flip; if (state.quarter % 2 == 1) state.quarter = (state.quarter + 2) % 4; state.crop = new RectF(0, 0, 1, 1); refresh(); }));
            r.addView(Ui.button(this, "⟳ Rotate", -1, v -> { push(); state.quarter = (state.quarter + 1) % 4; state.crop = new RectF(0, 0, 1, 1); refresh(); }));
            String[] names = {"Free", "1:1", "4:3", "3:4", "16:9", "9:16", "3:2", "2:3"};
            float[] values = {0, 1, 4 / 3f, 3 / 4f, 16 / 9f, 9 / 16f, 3 / 2f, 2 / 3f};
            for (int k = 0; k < names.length; k++) {
                float value = values[k];
                r.addView(Ui.button(this, names[k], -1, v -> { push(); view.ratio = value; view.applyRatio(); state.crop = new RectF(view.crop); }));
            }
            slider("Straighten", -45, 45, Math.round(state.straighten), v -> state.straighten = v);
        } else if (tab.equals("Filters")) {
            LinearLayout r = strip();
            for (int k = 0; k < EditState.FILTERS.length; k++) {
                int f = k;
                r.addView(Ui.button(this, EditState.FILTERS[k], state.filter == k ? GOLD : -1, v -> { push(); state.filter = f; refresh(); }));
            }
        } else if (tab.equals("Adjust")) {
            slider("Brightness", -100, 100, Math.round(state.brightness * 100), v -> state.brightness = v / 100f);
            slider("Contrast", -50, 100, Math.round(state.contrast * 100), v -> state.contrast = v / 100f);
            slider("Saturation", -100, 100, Math.round(state.saturation * 100), v -> state.saturation = v / 100f);
            slider("Warmth", -100, 100, Math.round(state.warmth * 100), v -> state.warmth = v / 100f);
        } else if (tab.equals("Draw")) {
            colorStrip();
            LinearLayout r = strip();
            r.addView(Ui.button(this, "Pen", -1, v -> view.brush = 0.006f));
            r.addView(Ui.button(this, "Marker", -1, v -> view.brush = 0.02f));
            r.addView(Ui.button(this, "Highlighter", -1, v -> { view.brush = 0.045f; view.color = (view.color & 0x00FFFFFF) | 0x66000000; }));
            r.addView(Ui.button(this, "Undo stroke", -1, v -> step(undo, redo)));
        } else if (tab.equals("Stickers")) {
            LinearLayout r = strip();
            for (String s : new String[]{"😀", "😍", "😎", "❤️", "🔥", "⭐", "🎉", "🌸", "👑", "👍"})
                r.addView(Ui.button(this, s, -1, v -> { view.stamp = s; view.stampSize = 0.16f; view.mode = EditView.PLACE; Ui.toast(this, "Tap the photo to place it"); }));
        } else {
            colorStrip();
            strip().addView(Ui.button(this, "+ Add text", GOLD, v -> {
                EditText e = new EditText(this);
                new AlertDialog.Builder(this).setTitle("Text").setView(e).setPositiveButton("OK", (d, w) -> {
                    String s = e.getText().toString().trim();
                    if (s.isEmpty()) return;
                    view.stamp = s;
                    view.stampSize = 0.08f;
                    view.mode = EditView.PLACE;
                    Ui.toast(this, "Tap the photo to place it");
                }).show();
            }));
        }
    }

    private void colorStrip() {
        LinearLayout r = strip();
        for (int c : COLORS) r.addView(Ui.button(this, "⬤", c == Color.BLACK ? 0xFF444444 : c, v -> view.color = c));
    }

    private void slider(String name, int min, int max, int value, java.util.function.IntConsumer set) {
        LinearLayout r = Ui.row(this);
        TextView label = Ui.text(this, name + " " + value, 13, -1);
        label.setPadding(Ui.dp(this, 16), 0, 0, 0);
        r.addView(label, new LinearLayout.LayoutParams(Ui.dp(this, 130), -2));
        SeekBar s = new SeekBar(this);
        s.setMin(min);
        s.setMax(max);
        s.setProgress(value);
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onStartTrackingTouch(SeekBar b) { push(); }
            public void onStopTrackingTouch(SeekBar b) { }
            public void onProgressChanged(SeekBar b, int p, boolean user) {
                if (!user) return;
                set.accept(p);
                label.setText(name + " " + p);
                preview();
            }
        });
        r.addView(s, Ui.weight());
        panel.addView(r);
    }

    private void save() {
        if (full == null || saving) return;
        saving = true;
        Ui.toast(this, "Saving…");
        EditState s = state.copy();
        String path = getIntent().getStringExtra("path");
        String folder = path != null && (path.startsWith("DCIM/") || path.startsWith("Pictures/")) ? path : "Pictures/Gallery/";
        new Thread(() -> {
            Uri out = null;
            try {
                Bitmap result = s.render(full, true);
                ContentValues v = new ContentValues();
                v.put(MediaStore.MediaColumns.DISPLAY_NAME, "EDIT_" + System.currentTimeMillis() + ".jpg");
                v.put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg");
                v.put(MediaStore.MediaColumns.RELATIVE_PATH, folder);
                v.put(MediaStore.MediaColumns.IS_PENDING, 1);
                out = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
                try (OutputStream o = getContentResolver().openOutputStream(out)) {
                    if (!result.compress(Bitmap.CompressFormat.JPEG, 95, o)) throw new java.io.IOException();
                }
                v.clear();
                v.put(MediaStore.MediaColumns.IS_PENDING, 0);
                getContentResolver().update(out, v, null, null);
                runOnUiThread(() -> { Ui.toast(this, "Saved as a copy"); finish(); });
            } catch (Exception | OutOfMemoryError e) {
                if (out != null) getContentResolver().delete(out, null, null);
                runOnUiThread(() -> { saving = false; Ui.toast(this, "Save failed"); });
            }
        }).start();
    }

    @Override public void onBackPressed() {
        if (undo.isEmpty()) { super.onBackPressed(); return; }
        new AlertDialog.Builder(this).setMessage("Save your changes or discard them?")
                .setPositiveButton("Save", (d, w) -> save())
                .setNegativeButton("Discard", (d, w) -> finish())
                .setNeutralButton("Cancel", null).show();
    }
}
