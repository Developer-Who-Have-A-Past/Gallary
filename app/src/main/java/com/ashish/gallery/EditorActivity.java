package com.ashish.gallery;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.ContentValues;
import android.content.Intent;
import android.graphics.*;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.io.OutputStream;
import java.util.*;
import java.util.concurrent.*;

/** Five tabs like the reference editor: Transform, Filters, Adjust, Decorate, Tools. */
public class EditorActivity extends Activity implements EditView.Listener {
    private static final int GOLD = 0xFFF2D35E, WHITE = 0xFFFFFFFF, DIM = 0xFF666666, PANEL = 0xFF1E1E1E;
    private static final int[] COLORS = {0xFFFFFFFF, 0xFF000000, 0xFFE53935, 0xFFFB8C00, 0xFFFDD835, 0xFF43A047,
            0xFF00ACC1, 0xFF1E88E5, 0xFF8E24AA, 0xFFEC407A};
    private static final int REQ_REPLACE = 5;

    private Uri uri;
    private Bitmap full, small, thumb;
    private EditState state = new EditState();
    private final Deque<EditState> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    private final ExecutorService renderer = Executors.newSingleThreadExecutor();
    private volatile int version;
    private EditState pending;
    private EditView view;
    private LinearLayout panel, tabs;
    private TextView undoButton, redoButton;
    private int tab, sub = -1, tool = EditState.BRIGHT, decorate = 0, geo = 0, selected = -1;
    private boolean portrait = true, saving, erasing;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        uri = getIntent().getData();
        LinearLayout root = Ui.column(this);
        LinearLayout top = Ui.row(this);
        undoButton = Ui.button(this, "↶", DIM, v -> step(undo, redo));
        redoButton = Ui.button(this, "↷", DIM, v -> step(redo, undo));
        undoButton.setTextSize(22);
        redoButton.setTextSize(22);
        top.addView(undoButton);
        top.addView(redoButton);
        top.addView(new View(this), Ui.spacer());
        top.addView(Ui.button(this, "Revert", WHITE, v -> { push(); state = new EditState(); selected = -1; refresh(); }));
        top.addView(Ui.button(this, "Save", WHITE, v -> save()));
        top.addView(Ui.iconButton(this, R.drawable.ic_more, WHITE, "More options", this::more));
        root.addView(top);
        view = new EditView(this, this);
        root.addView(view, Ui.fill());
        panel = Ui.column(this);
        panel.setFitsSystemWindows(false);
        panel.setMinimumHeight(Ui.dp(this, 150));
        panel.setGravity(Gravity.BOTTOM);
        root.addView(panel);
        tabs = Ui.row(this);
        tabs.setGravity(Gravity.CENTER);
        int[] icons = {R.drawable.ic_crop, R.drawable.ic_filter, R.drawable.ic_sun, R.drawable.ic_smile, R.drawable.ic_tools};
        String[] names = {"Transform", "Filters", "Adjust", "Decorate", "Tools"};
        for (int k = 0; k < icons.length; k++) {
            int index = k;
            tabs.addView(Ui.iconButton(this, icons[k], WHITE, names[k], v -> {
                tab = index;
                sub = -1;
                erasing = false;
                selected = -1;
                refresh();
            }), Ui.weight());
        }
        root.addView(tabs);
        setContentView(root);

        new Thread(() -> {
            try {
                Bitmap bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(getContentResolver(), uri), (d, i, s) -> {
                    d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                    int big = Math.max(i.getSize().getWidth(), i.getSize().getHeight());
                    if (big > 4096) d.setTargetSampleSize((big + 4095) / 4096);
                });
                Bitmap prev = fit(bmp, 1280), tiny = fit(bmp, 160);
                runOnUiThread(() -> { full = bmp; small = prev; thumb = tiny; refresh(); });
            } catch (Exception | OutOfMemoryError e) {
                runOnUiThread(() -> { Ui.toast(this, "Cannot edit this image"); finish(); });
            }
        }).start();
    }

    @Override protected void onDestroy() { super.onDestroy(); renderer.shutdownNow(); }

    private static Bitmap fit(Bitmap b, int side) {
        float k = Math.min(1f, (float) side / Math.max(b.getWidth(), b.getHeight()));
        return Bitmap.createScaledBitmap(b, Math.max(1, Math.round(b.getWidth() * k)), Math.max(1, Math.round(b.getHeight() * k)), true);
    }

    // ---------- history and preview ----------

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
        selected = -1;
        refresh();
    }

    /** Renders off the UI thread; only the newest request is shown. */
    private void preview() {
        if (small == null) return;
        undoButton.setTextColor(undo.isEmpty() ? DIM : WHITE);
        redoButton.setTextColor(redo.isEmpty() ? DIM : WHITE);
        boolean cropping = tab == 0;
        int mine = ++version;
        EditState s = state.copy();
        renderer.execute(() -> {
            if (mine != version) return;
            try {
                Bitmap out = s.render(small, !cropping);
                runOnUiThread(() -> {
                    if (mine != version) return;
                    view.bitmap = out;
                    view.marks = state.marks;
                    view.invalidate();
                });
            } catch (Exception | OutOfMemoryError e) {
                runOnUiThread(() -> Ui.toast(this, "Not enough memory for this edit"));
            }
        });
    }

    private void refresh() {
        if (small == null) return;
        view.mode = tab == 0 ? EditView.CROP
                : tab == 3 ? (decorate != 0 ? EditView.MOVE : erasing ? EditView.ERASE : EditView.BRUSH)
                : tab == 4 ? (sub == 0 ? EditView.BRUSH : sub == 1 ? EditView.LASSO : sub == 2 ? EditView.PICK : EditView.NONE)
                : EditView.NONE;
        if (tab == 4 && sub == 0) { view.brushType = EditState.HEAL; view.brush = Math.max(view.brush, 0.04f); }
        else if (view.brushType == EditState.HEAL) { view.brushType = EditState.PEN; view.brush = 0.012f; }
        view.crop = new RectF(state.crop);
        view.selected = selected;
        for (int k = 0; k < tabs.getChildCount(); k++) ((ImageView) tabs.getChildAt(k)).setColorFilter(k == tab ? GOLD : WHITE);
        panel.removeAllViews();
        if (tab == 0) transformPanel();
        else if (tab == 1) filterPanel();
        else if (tab == 2) adjustPanel();
        else if (tab == 3) decoratePanel();
        else toolsPanel();
        preview();
    }

    // ---------- small building blocks ----------

    private LinearLayout strip() {
        LinearLayout r = Ui.row(this);
        r.setGravity(Gravity.CENTER);
        panel.addView(Ui.scroll(this, r));
        return r;
    }

    private void title(String s) {
        TextView t = Ui.text(this, s, 12, WHITE);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 4));
        panel.addView(t, new LinearLayout.LayoutParams(-1, -2));
    }

    private void ruler(int min, int max, float value, java.util.function.IntConsumer set) {
        panel.addView(new RulerView(this, min, max, Math.round(value), new RulerView.Listener() {
            public void start() { push(); }
            public void change(int v) { set.accept(v); preview(); }
        }), new LinearLayout.LayoutParams(-1, -2));
    }

    private ImageView round(LinearLayout row, int icon, String name, boolean on, Runnable run) {
        ImageView v = Ui.iconButton(this, icon, on ? 0xFF000000 : WHITE, name, x -> run.run());
        v.setBackground(Ui.round(this, on ? WHITE : PANEL, 24));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48));
        lp.setMargins(Ui.dp(this, 5), Ui.dp(this, 4), Ui.dp(this, 5), Ui.dp(this, 4));
        row.addView(v, lp);
        return v;
    }

    private TextView chip(LinearLayout row, String s, boolean on, Runnable run) {
        TextView t = Ui.button(this, s, on ? GOLD : WHITE, v -> run.run());
        row.addView(t);
        return t;
    }

    private void colors(java.util.function.IntConsumer pick) {
        LinearLayout r = strip();
        for (int c : COLORS) {
            View dot = new View(this);
            android.graphics.drawable.GradientDrawable g = Ui.round(this, c, 14);
            g.setStroke(Ui.dp(this, view.color == c ? 3 : 1), view.color == c ? GOLD : DIM);
            dot.setBackground(g);
            dot.setOnClickListener(v -> pick.accept(c));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(this, 28), Ui.dp(this, 28));
            lp.setMargins(Ui.dp(this, 5), Ui.dp(this, 4), Ui.dp(this, 5), Ui.dp(this, 4));
            r.addView(dot, lp);
        }
    }

    // ---------- 1. transform ----------

    private void resetCrop() { state.crop = new RectF(0, 0, 1, 1); }

    private void transformPanel() {
        if (sub == 2) { // ratios
            LinearLayout o = strip();
            chip(o, "▯ Portrait", portrait, () -> { portrait = true; refresh(); });
            chip(o, "▭ Landscape", !portrait, () -> { portrait = false; refresh(); });
            LinearLayout r = strip();
            chip(r, "Free", view.ratio == 0, () -> setRatio(0, 0));
            int[][] list = {{1, 1}, {3, 4}, {9, 16}, {2, 3}, {3, 5}, {4, 5}, {5, 7}};
            for (int[] x : list) {
                int a = portrait ? x[0] : x[1], b = portrait ? x[1] : x[0];
                chip(r, a + ":" + b, false, () -> setRatio(a, b));
            }
        } else if (sub == 3) { // straighten and perspective
            title(new String[]{"Straighten", "Horizontal", "Vertical"}[geo]);
            LinearLayout r = strip();
            int[] icons = {R.drawable.ic_straighten, R.drawable.ic_horizontal, R.drawable.ic_vertical};
            for (int k = 0; k < 3; k++) {
                int mode = k;
                round(r, icons[k], "Perspective mode", geo == k, () -> { geo = mode; refresh(); });
            }
            if (geo == 0) ruler(-45, 45, state.straighten, v -> state.straighten = v);
            else if (geo == 1) ruler(-100, 100, state.horizontal * 100, v -> state.horizontal = v / 100f);
            else ruler(-100, 100, state.vertical * 100, v -> state.vertical = v / 100f);
        }
        LinearLayout r = strip();
        round(r, R.drawable.ic_flip, "Flip", false, () -> {
            push();
            state.flip = !state.flip;
            if (state.quarter % 2 == 1) state.quarter = (state.quarter + 2) % 4;
            resetCrop();
            refresh();
        });
        round(r, R.drawable.ic_rotate, "Rotate", false, () -> { push(); state.quarter = (state.quarter + 1) % 4; resetCrop(); refresh(); });
        round(r, R.drawable.ic_ratio, "Aspect ratio", sub == 2, () -> { sub = sub == 2 ? -1 : 2; refresh(); });
        round(r, R.drawable.ic_straighten, "Straighten", sub == 3, () -> { sub = sub == 3 ? -1 : 3; refresh(); });
    }

    private void setRatio(int a, int b) {
        if (view.bitmap == null) return;
        push();
        view.ratio = a == 0 ? 0 : a / (float) b;
        view.applyRatio();
        state.crop = new RectF(view.crop);
        refresh();
    }

    // ---------- 2. filters ----------

    private void filterPanel() {
        title(EditState.FILTERS[state.filter]);
        if (state.filter != 0) ruler(0, 100, state.strength * 100, v -> state.strength = v / 100f);
        LinearLayout r = strip();
        for (int k = 0; k < EditState.FILTERS.length; k++) {
            int f = k;
            EditState demo = new EditState();
            demo.filter = k;
            ImageView v = new ImageView(this);
            v.setImageBitmap(demo.render(thumb, false));
            v.setScaleType(ImageView.ScaleType.CENTER_CROP);
            v.setContentDescription(EditState.FILTERS[k]);
            int pad = Ui.dp(this, state.filter == k ? 2 : 0);
            v.setPadding(pad, pad, pad, pad);
            v.setBackgroundColor(state.filter == k ? WHITE : 0);
            v.setOnClickListener(x -> { push(); state.filter = f; state.strength = 1; refresh(); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(this, 52), Ui.dp(this, 60));
            lp.setMargins(Ui.dp(this, 3), 0, Ui.dp(this, 3), 0);
            r.addView(v, lp);
        }
    }

    // ---------- 3. adjust ----------

    private void adjustPanel() {
        title(EditState.TOOLS[tool]);
        LinearLayout r = strip();
        chip(r, "Auto", false, () -> {
            push();
            int[] px = new int[thumb.getWidth() * thumb.getHeight()];
            thumb.getPixels(px, 0, thumb.getWidth(), 0, 0, thumb.getWidth(), thumb.getHeight());
            float[] a = Pix.auto(px);
            state.adjust[EditState.BRIGHT] = a[0];
            state.adjust[EditState.CONTRAST] = a[1];
            refresh();
        });
        String[] glyph = {"◐", "☀", "±", "◑", "◒", "◓", "◉", "✚", "♨", "△", "▲"};
        for (int k = 0; k < EditState.TOOLS.length; k++) {
            int t = k;
            TextView c = chip(r, glyph[k], false, () -> { tool = t; refresh(); });
            c.setTextSize(20);
            c.setTextColor(tool == k ? 0xFF000000 : WHITE);
            c.setContentDescription(EditState.TOOLS[k]);
            c.setBackground(Ui.round(this, tool == k ? WHITE : PANEL, 24));
        }
        ruler(tool == EditState.SHARP ? 0 : -100, 100, state.adjust[tool] * 100, v -> state.adjust[tool] = v / 100f);
    }

    // ---------- 4. decorate ----------

    private void decoratePanel() {
        boolean picked = selected >= 0 && selected < state.marks.size();
        if (decorate == 0) { // draw
            colors(c -> { view.color = c; erasing = false; refresh(); });
            LinearLayout r = strip();
            round(r, R.drawable.ic_pencil, "Pen", !erasing && view.brushType == EditState.PEN, () -> brush(EditState.PEN, 0.012f));
            round(r, R.drawable.ic_marker, "Highlighter", !erasing && view.brushType == EditState.HIGHLIGHT, () -> brush(EditState.HIGHLIGHT, 0.045f));
            round(r, R.drawable.ic_mosaic, "Mosaic", !erasing && view.brushType == EditState.MOSAIC, () -> brush(EditState.MOSAIC, 0.07f));
            round(r, R.drawable.ic_eraser, "Eraser", erasing, () -> { erasing = true; refresh(); });
            chip(r, "Thin", false, () -> view.brush *= 0.7f);
            chip(r, "Thick", false, () -> view.brush *= 1.4f);
        } else if (decorate == 1) { // stickers
            LinearLayout r = strip();
            String[] stickers = {"😀", "😂", "😍", "😎", "🥳", "😢", "❤️", "💕", "🔥", "✨", "⭐", "🎉", "🎂", "🌸", "🌈", "👑", "🕶️", "👍", "🙏", "📍"};
            for (String s : stickers) chip(r, s, false, () -> addText(s, 0.16f)).setTextSize(26);
        } else { // text
            if (picked && state.marks.get(selected).type == EditState.TEXT) {
                colors(c -> { view.color = c; change(m -> m.color = c); });
                LinearLayout r = strip();
                chip(r, "Font", false, () -> change(m -> m.font = (m.font + 1) % 6));
                chip(r, "Align", false, () -> change(m -> m.align = (m.align + 1) % 3));
                chip(r, "Background", false, () -> change(m -> m.box = !m.box));
                chip(r, "Edit", false, () -> typeText(state.marks.get(selected).text));
            }
            strip().addView(Ui.button(this, "+ Add text", GOLD, v -> { selected = -1; typeText(""); }));
        }
        if (decorate != 0 && picked) {
            LinearLayout r = strip();
            chip(r, "Smaller", false, () -> change(m -> m.size *= 0.85f));
            chip(r, "Bigger", false, () -> change(m -> m.size *= 1.18f));
            chip(r, "Remove", false, () -> { push(); state.marks.remove(selected); selected = -1; refresh(); });
        }
        LinearLayout r = strip();
        String[] names = {"Draw", "Stickers", "Text"};
        for (int k = 0; k < 3; k++) {
            int d = k;
            chip(r, names[k], decorate == k, () -> { decorate = d; selected = -1; erasing = false; refresh(); });
        }
    }

    private void brush(int type, float size) {
        erasing = false;
        view.brushType = type;
        view.brush = size;
        refresh();
    }

    private void change(java.util.function.Consumer<EditState.Mark> edit) {
        if (selected < 0 || selected >= state.marks.size()) return;
        push();
        EditState.Mark m = state.marks.get(selected).copy();
        edit.accept(m);
        state.marks.set(selected, m);
        refresh();
    }

    private void addText(String s, float size) {
        push();
        EditState.Mark m = new EditState.Mark();
        m.type = EditState.TEXT;
        m.text = s;
        m.size = size;
        m.color = view.color;
        m.x = 0.5f;
        m.y = 0.5f;
        state.marks.add(m);
        selected = state.marks.size() - 1;
        Ui.toast(this, "Drag it into place");
        refresh();
    }

    private void typeText(String old) {
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        e.setText(old);
        new AlertDialog.Builder(this).setTitle("Text").setView(e).setPositiveButton("Done", (d, w) -> {
            String s = e.getText().toString().trim();
            if (s.isEmpty()) return;
            if (old.isEmpty()) addText(s, 0.08f);
            else change(m -> m.text = s);
        }).setNegativeButton("Cancel", null).show();
    }

    // ---------- 5. tools ----------

    private void toolsPanel() {
        String[] hints = {"Paint over a small spot to remove it", "Draw around something to lift it as a sticker", "Tap the colour you want to keep"};
        if (sub >= 0) title(hints[sub]);
        if (sub == 2 && state.spotHue >= 0) chip(strip(), "Show all colours", false, () -> { push(); state.spotHue = -1; refresh(); });
        LinearLayout r = strip();
        String[] names = {"Spot eraser", "Lasso", "Spot colour"};
        for (int k = 0; k < names.length; k++) {
            int t = k;
            TextView c = chip(r, names[k], sub == k, () -> { sub = t; refresh(); });
            c.setBackground(Ui.round(this, PANEL, 14));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(this, 104), Ui.dp(this, 64));
            lp.setMargins(Ui.dp(this, 4), Ui.dp(this, 8), Ui.dp(this, 4), Ui.dp(this, 8));
            c.setLayoutParams(lp);
        }
    }

    // ---------- touches from the picture ----------

    @Override public void cropStart() { pending = state.copy(); }

    @Override public void cropEnd() {
        if (!view.crop.equals(state.crop)) { remember(pending); state.crop = new RectF(view.crop); preview(); }
    }

    @Override public void stroke(EditState.Mark m) { push(); state.marks.add(m); preview(); }

    @Override public void erase(float x, float y) {
        for (int i = state.marks.size() - 1; i >= 0; i--) {
            EditState.Mark m = state.marks.get(i);
            for (PointF p : m.points)
                if (Math.hypot(p.x - x, p.y - y) < 0.03 + m.size / 2) {
                    push();
                    state.marks.remove(i);
                    preview();
                    return;
                }
        }
    }

    @Override public void pick(float x, float y) {
        EditState plain = state.copy();
        plain.spotHue = -1;
        plain.marks.clear();
        Bitmap b = plain.render(small, true);
        float hue = Pix.hue(b.getPixel(Math.min(b.getWidth() - 1, (int) (x * b.getWidth())), Math.min(b.getHeight() - 1, (int) (y * b.getHeight()))));
        if (hue < 0) { Ui.toast(this, "Tap a more colourful part"); return; }
        push();
        state.spotHue = hue;
        refresh();
    }

    @Override public void lasso(EditState.Mark shape) {
        if (shape.points.size() < 8) return;
        EditState plain = state.copy();
        plain.marks.clear();
        Bitmap b = plain.render(small, true);
        Path path = new Path();
        for (int i = 0; i < shape.points.size(); i++) {
            PointF p = shape.points.get(i);
            if (i == 0) path.moveTo(p.x * b.getWidth(), p.y * b.getHeight());
            else path.lineTo(p.x * b.getWidth(), p.y * b.getHeight());
        }
        path.close();
        RectF r = new RectF();
        path.computeBounds(r, true);
        if (r.width() < 8 || r.height() < 8) return;
        Bitmap cut = Bitmap.createBitmap((int) r.width(), (int) r.height(), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(cut);
        c.translate(-r.left, -r.top);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setShader(new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        c.drawPath(path, paint);
        push();
        EditState.Mark m = new EditState.Mark();
        m.type = EditState.CUTOUT;
        m.image = cut;
        m.size = r.width() / b.getWidth();
        m.x = r.centerX() / b.getWidth();
        m.y = r.centerY() / b.getHeight();
        state.marks.add(m);
        selected = state.marks.size() - 1;
        tab = 3;
        decorate = 1;
        sub = -1;
        Ui.toast(this, "Cut-out made. Drag it to move.");
        refresh();
    }

    @Override public void select(int index) {
        if (index == selected) return;
        selected = index;
        if (index >= 0 && state.marks.get(index).type == EditState.TEXT) {
            String s = state.marks.get(index).text;
            if (s.length() > 3) decorate = 2;
        }
        // rebuild the buttons after this touch has finished
        panel.post(this::refresh);
    }

    @Override public void moved(int index, float dx, float dy) {
        selected = index;
        change(m -> { m.x = Math.max(0, Math.min(1, m.x + dx)); m.y = Math.max(0, Math.min(1, m.y + dy)); });
    }

    // ---------- saving ----------

    private void more(View anchor) {
        PopupMenu m = new PopupMenu(this, anchor);
        m.getMenu().add("Save as copy");
        m.getMenu().add("Replace original");
        m.setOnMenuItemClickListener(i -> {
            if (i.getTitle().toString().equals("Save as copy")) save();
            else confirmReplace();
            return true;
        });
        m.show();
    }

    private void confirmReplace() {
        String type = getContentResolver().getType(uri);
        if (!"image/jpeg".equals(type) && !"image/png".equals(type)) { Ui.toast(this, "Only JPG and PNG can be replaced. Use Save."); return; }
        new AlertDialog.Builder(this).setMessage("Replace the original photo? It cannot be undone, and camera details are lost.")
                .setPositiveButton("Replace", (d, w) -> {
                    PendingIntent p = MediaStore.createWriteRequest(getContentResolver(), List.of(uri));
                    try { startIntentSenderForResult(p.getIntentSender(), REQ_REPLACE, null, 0, 0, 0); }
                    catch (Exception e) { Ui.toast(this, "Could not replace"); }
                }).setNegativeButton("Cancel", null).show();
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        if (code == REQ_REPLACE && result == RESULT_OK) write(true);
    }

    private void save() { write(false); }

    private void write(boolean replace) {
        if (full == null || saving) return;
        saving = true;
        Ui.toast(this, "Saving…");
        EditState s = state.copy();
        String path = getIntent().getStringExtra("path");
        String folder = path != null && (path.startsWith("DCIM/") || path.startsWith("Pictures/")) ? path : "Pictures/Gallery/";
        renderer.execute(() -> {
            Uri created = null;
            try {
                Bitmap result = s.render(full, true);
                Uri target = uri;
                Bitmap.CompressFormat format = Bitmap.CompressFormat.JPEG;
                ContentValues v = new ContentValues();
                if (replace) {
                    if ("image/png".equals(getContentResolver().getType(uri))) format = Bitmap.CompressFormat.PNG;
                } else {
                    v.put(MediaStore.MediaColumns.DISPLAY_NAME, "EDIT_" + System.currentTimeMillis() + ".jpg");
                    v.put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg");
                    v.put(MediaStore.MediaColumns.RELATIVE_PATH, folder);
                    v.put(MediaStore.MediaColumns.IS_PENDING, 1);
                    created = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
                    target = created;
                }
                try (OutputStream o = getContentResolver().openOutputStream(target, "wt")) {
                    if (!result.compress(format, 95, o)) throw new java.io.IOException();
                }
                if (created != null) {
                    v.clear();
                    v.put(MediaStore.MediaColumns.IS_PENDING, 0);
                    getContentResolver().update(created, v, null, null);
                }
                runOnUiThread(() -> { Ui.toast(this, replace ? "Saved" : "Saved as a copy"); finish(); });
            } catch (Exception | OutOfMemoryError e) {
                if (created != null) getContentResolver().delete(created, null, null);
                runOnUiThread(() -> { saving = false; Ui.toast(this, "Save failed"); });
            }
        });
    }

    @Override public void onBackPressed() {
        if (undo.isEmpty()) { super.onBackPressed(); return; }
        new AlertDialog.Builder(this).setMessage("Save your changes or discard them?")
                .setPositiveButton("Save", (d, w) -> save())
                .setNegativeButton("Discard", (d, w) -> finish())
                .setNeutralButton("Cancel", null).show();
    }
}
