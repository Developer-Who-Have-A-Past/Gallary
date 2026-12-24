package com.ashish.gallery;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.text.format.DateFormat;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;

/** Pictures / Albums / Collections / Menu, plus the lists they open. */
public class MainActivity extends Activity {
    static List<Media> current = new ArrayList<>(); // list shown by the viewer
    private static final int DARK = 0xFF2B2118, ACCENT = 0xFF8A5A1E, NAVY = 0xFF1C3A4A;
    private static final int REQ_CHANGE = 1, REQ_PRIVATE = 2;

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private List<Media> all = new ArrayList<>(), trash = new ArrayList<>();
    private final LinkedHashMap<Long, Media> selected = new LinkedHashMap<>();
    private String tab = "Pictures", page = null, pageTitle, query = "";
    private LinearLayout root;
    private ListView list;
    private Runnable afterChange;
    private List<String> vaultPending;
    private boolean busy;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Vault.wipeTemp(this);
        root = Ui.column(this);
        setContentView(root);
        String[] perms = Build.VERSION.SDK_INT >= 33
                ? new String[]{Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.ACCESS_MEDIA_LOCATION}
                : new String[]{Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.ACCESS_MEDIA_LOCATION};
        if (checkSelfPermission(perms[0]) != PackageManager.PERMISSION_GRANTED) requestPermissions(perms, 9);
    }

    @Override protected void onResume() { super.onResume(); reload(); }
    @Override public void onRequestPermissionsResult(int r, String[] p, int[] g) { reload(); }

    private void reload() {
        io.execute(() -> {
            List<Media> a = Media.load(this, false), t = Media.load(this, true);
            runOnUiThread(() -> { all = a; trash = t; draw(); });
        });
    }

    private Set<String> hidden() { return new HashSet<>(Lock.prefs(this).getStringSet("hidden", new HashSet<>())); }

    private List<Media> visible() {
        Set<String> h = hidden();
        List<Media> out = new ArrayList<>();
        for (Media m : all) if (!h.contains(m.path)) out.add(m);
        return out;
    }

    private List<Media> filter(String key) {
        List<Media> out = new ArrayList<>();
        if ("trash".equals(key)) return trash;
        long week = System.currentTimeMillis() - 7L * 24 * 3600 * 1000;
        String q = query.toLowerCase();
        for (Media m : visible()) {
            boolean ok;
            if (key == null) ok = true;
            else if (key.equals("videos")) ok = m.video;
            else if (key.equals("fav")) ok = m.favourite;
            else if (key.equals("recent")) ok = m.taken > week;
            else if (key.equals("shots")) ok = m.name.toLowerCase().contains("screenshot") || m.path.contains("Screenshot");
            else if (key.equals("gif")) ok = m.mime.equals("image/gif") || m.path.contains("Animated Gifs");
            else if (key.equals("selfie")) ok = m.name.toLowerCase().contains("selfie") || m.path.toLowerCase().contains("selfie");
            else if (key.equals("pano")) ok = !m.video && m.height > 0 && m.width >= 2 * m.height && !m.path.contains("Screenshot");
            else if (key.equals("search")) ok = (m.name + " " + m.album + " " + DateFormat.format("d MMMM yyyy", m.taken)).toLowerCase().contains(q);
            else ok = m.path.equals(key);
            if (ok) out.add(m);
        }
        return out;
    }

    private void open(String key, String title) { page = key; pageTitle = title; selected.clear(); list = null; draw(); }

    @Override public void onBackPressed() {
        if (!selected.isEmpty()) { selected.clear(); draw(); }
        else if (page != null) open(null, null);
        else super.onBackPressed();
    }

    // ---------- screen ----------

    private void draw() {
        int pos = list == null ? 0 : list.getFirstVisiblePosition();
        root.removeAllViews();
        LinearLayout top = Ui.row(this);
        if (!selected.isEmpty()) {
            top.addView(Ui.button(this, "✕", DARK, v -> onBackPressed()));
            top.addView(Ui.text(this, selected.size() + " selected", 20, DARK), Ui.weight());
            top.addView(Ui.button(this, "All", DARK, v -> {
                for (Media m : page == null ? visible() : filter(page)) selected.put(m.id, m);
                draw();
            }));
        } else {
            if (page != null) top.addView(Ui.button(this, "‹", DARK, v -> onBackPressed()));
            TextView title = Ui.text(this, page != null ? pageTitle : tab, 24, DARK);
            title.setPadding(Ui.dp(this, 16), Ui.dp(this, 18), 0, Ui.dp(this, 14));
            top.addView(title, Ui.weight());
            TextView find = Ui.button(this, "", DARK, v -> search());
            Ui.icon(find, R.drawable.ic_search, DARK, 0);
            find.setCompoundDrawablePadding(0);
            top.addView(find);
        }
        root.addView(top);

        list = new ListView(this);
        list.setDivider(null);
        List<View> rows = new ArrayList<>();
        if (page != null) grid(filter(page), page.equals("trash"));
        else if (tab.equals("Pictures")) grid(visible(), false);
        else {
            if (tab.equals("Albums")) albums(rows);
            else if (tab.equals("Collections")) collections(rows);
            else menu(rows);
            list.setAdapter(new BaseAdapter() {
                public int getCount() { return rows.size(); }
                public Object getItem(int i) { return i; }
                public long getItemId(int i) { return i; }
                public int getViewTypeCount() { return 1; }
                public int getItemViewType(int i) { return IGNORE_ITEM_VIEW_TYPE; }
                public View getView(int i, View old, ViewGroup p) { return rows.get(i); }
            });
        }
        list.setSelection(pos);
        root.addView(list, Ui.fill());

        if (!selected.isEmpty()) root.addView(Ui.scroll(this, actions()));
        else if (page == null) {
            LinearLayout nav = Ui.row(this);
            nav.setPadding(Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 8), Ui.dp(this, 6));
            String[] names = {"Pictures", "Albums", "Collections", "Menu"};
            int[] icons = {R.drawable.ic_pictures, R.drawable.ic_albums, R.drawable.ic_collections, R.drawable.ic_menu};
            for (int k = 0; k < names.length; k++) {
                String t = names[k];
                boolean on = t.equals(tab);
                TextView b = Ui.button(this, t, on ? NAVY : DARK, v -> { tab = t; list = null; draw(); });
                b.setTextSize(11);
                b.setSingleLine(true);
                b.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
                Ui.icon(b, icons[k], on ? NAVY : DARK, 1);
                if (on) b.setBackground(Ui.round(this, 0x261C3A4A, 18));
                nav.addView(b, Ui.weight());
            }
            root.addView(nav);
        }
    }

    /** Date headers and rows of thumbnails inside one ListView. */
    private void grid(List<Media> items, boolean isTrash) {
        int cols = getResources().getConfiguration().screenWidthDp / 100;
        int cell = getResources().getDisplayMetrics().widthPixels / cols;
        List<Object> rows = new ArrayList<>();
        String day = null;
        List<Media> line = null;
        for (Media m : items) {
            String d = DateFormat.format("d MMM yyyy", m.taken).toString();
            if (!d.equals(day)) { day = d; rows.add(d); line = null; }
            if (line == null || line.size() == cols) { line = new ArrayList<>(); rows.add(line); }
            line.add(m);
        }
        if (rows.isEmpty()) rows.add("Nothing here yet");
        list.setAdapter(new BaseAdapter() {
            public int getCount() { return rows.size(); }
            public Object getItem(int i) { return rows.get(i); }
            public long getItemId(int i) { return i; }
            public int getViewTypeCount() { return 2; }
            public int getItemViewType(int i) { return rows.get(i) instanceof String ? 0 : 1; }
            public View getView(int i, View old, ViewGroup p) {
                Object o = rows.get(i);
                if (o instanceof String) {
                    TextView t = old != null ? (TextView) old : Ui.text(MainActivity.this, "", 14, DARK);
                    t.setPadding(Ui.dp(MainActivity.this, 14), Ui.dp(MainActivity.this, 14), 0, Ui.dp(MainActivity.this, 8));
                    t.setText((String) o);
                    return t;
                }
                LinearLayout r = old != null ? (LinearLayout) old : Ui.row(MainActivity.this);
                while (r.getChildCount() < cols) {
                    FrameLayout f = new FrameLayout(MainActivity.this);
                    ImageView img = new ImageView(MainActivity.this);
                    img.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    img.setPadding(2, 2, 2, 2);
                    f.addView(img, -1, -1);
                    TextView badge = Ui.text(MainActivity.this, "", 12, 0xFFFFFFFF);
                    badge.setShadowLayer(6, 0, 0, 0xFF000000);
                    badge.setPadding(10, 4, 10, 6);
                    f.addView(badge, new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM));
                    r.addView(f, new LinearLayout.LayoutParams(cell, cell));
                }
                @SuppressWarnings("unchecked") List<Media> ms = (List<Media>) o;
                for (int c = 0; c < cols; c++) {
                    FrameLayout f = (FrameLayout) r.getChildAt(c);
                    if (c >= ms.size()) { f.setVisibility(View.INVISIBLE); f.setOnClickListener(null); continue; }
                    Media m = ms.get(c);
                    f.setVisibility(View.VISIBLE);
                    ImageView img = (ImageView) f.getChildAt(0);
                    Thumbs.into(img, m);
                    boolean sel = selected.containsKey(m.id);
                    img.setAlpha(sel ? 0.4f : 1f);
                    ((TextView) f.getChildAt(1)).setText((sel ? "✔ " : "") + (m.favourite ? "♥ " : "")
                            + (m.video ? "▶ " + time(m.duration) : ""));
                    f.setOnClickListener(v -> {
                        if (!selected.isEmpty() || isTrash) toggle(m);
                        else {
                            current = items;
                            startActivity(new Intent(MainActivity.this, ViewerActivity.class).putExtra("i", items.indexOf(m)));
                        }
                    });
                    f.setOnLongClickListener(v -> { toggle(m); return true; });
                }
                return r;
            }
        });
    }

    static String time(long ms) { return String.format(Locale.US, "%d:%02d", ms / 60000, ms / 1000 % 60); }

    private void toggle(Media m) {
        if (selected.remove(m.id) == null) selected.put(m.id, m);
        draw();
    }

    private void heading(List<View> rows, String s) {
        TextView t = Ui.text(this, s, 16, ACCENT);
        t.setPadding(Ui.dp(this, 14), Ui.dp(this, 16), 0, Ui.dp(this, 8));
        rows.add(t);
    }

    private View card(String title, int count, Media cover) {
        FrameLayout f = new FrameLayout(this);
        f.setBackground(Ui.round(this, 0xFFD8D2C8, 16));
        f.setClipToOutline(true);
        ImageView img = new ImageView(this);
        img.setScaleType(ImageView.ScaleType.CENTER_CROP);
        if (cover != null) Thumbs.into(img, cover);
        f.addView(img, -1, -1);
        TextView t = Ui.text(this, title + "\n" + count, 14, 0xFFFFFFFF);
        t.setPadding(Ui.dp(this, 12), Ui.dp(this, 28), Ui.dp(this, 12), Ui.dp(this, 10));
        t.setShadowLayer(6, 0, 0, 0xFF000000);
        t.setMaxLines(2);
        t.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0, 0xCC000000}));
        f.addView(t, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        return f;
    }

    private void albums(List<View> rows) {
        LinkedHashMap<String, List<Media>> byPath = new LinkedHashMap<>();
        for (Media m : visible()) byPath.computeIfAbsent(m.path, k -> new ArrayList<>()).add(m);
        int size = (getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 36)) / 2;
        LinearLayout r = null;
        for (Map.Entry<String, List<Media>> e : byPath.entrySet()) {
            Media first = e.getValue().get(0);
            if (r == null || r.getChildCount() == 2) { r = Ui.row(this); r.setGravity(Gravity.TOP); rows.add(r); }
            View c = card(first.album, e.getValue().size(), first);
            c.setOnClickListener(v -> open(e.getKey(), first.album));
            c.setOnLongClickListener(v -> {
                new AlertDialog.Builder(this).setTitle("Hide \"" + first.album + "\"?")
                        .setMessage("It disappears from this app only. Other apps can still see the files. For real protection, use the Private album.")
                        .setPositiveButton("Hide", (d, w) -> Lock.unlock(this, () -> {
                            Set<String> h = hidden();
                            h.add(e.getKey());
                            Lock.prefs(this).edit().putStringSet("hidden", h).apply();
                            draw();
                        }, () -> { }))
                        .setNegativeButton("Cancel", null).show();
                return true;
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
            lp.setMargins(Ui.dp(this, 12), Ui.dp(this, 12), 0, 0);
            r.addView(c, lp);
        }
    }

    private void item(List<View> rows, int icon, String label, String count, Runnable run) {
        LinearLayout box = Ui.row(this);
        box.setBackground(Ui.round(this, 0xFFFFFFFF, 16));
        box.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 14));
        TextView t = Ui.text(this, label, 16, DARK);
        Ui.icon(t, icon, NAVY, 0);
        box.addView(t, Ui.weight());
        box.addView(Ui.text(this, count, 14, 0xFF8C857C));
        box.setOnClickListener(v -> run.run());
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(Ui.dp(this, 12), Ui.dp(this, 4), Ui.dp(this, 12), Ui.dp(this, 4));
        wrap.addView(box);
        rows.add(wrap);
    }

    private void smart(List<View> rows, int icon, String label, String key) {
        item(rows, icon, label, "" + filter(key).size(), () -> open(key, label));
    }

    private void collections(List<View> rows) {
        List<Media> vis = visible();
        String today = DateFormat.format("MMdd", System.currentTimeMillis()).toString();
        List<Media> memories = new ArrayList<>();
        for (Media m : vis)
            if (DateFormat.format("MMdd", m.taken).toString().equals(today) && System.currentTimeMillis() - m.taken > 300L * 86400000) memories.add(m);
        if (!memories.isEmpty()) {
            heading(rows, "On this day");
            View c = card("Memories", memories.size(), memories.get(0));
            c.setLayoutParams(new AbsListView.LayoutParams(-1, Ui.dp(this, 220)));
            c.setOnClickListener(v -> { current = memories; startActivity(new Intent(this, ViewerActivity.class).putExtra("slideshow", true)); });
            rows.add(c);
        }
        String[][] groups = {{"Videos", "videos"}, {"Screenshots", "shots"}, {"Favourites", "fav"},
                {"GIFs", "gif"}, {"Selfies", "selfie"}, {"Panoramas", "pano"}};
        int size = (getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 36)) / 2;
        LinearLayout r = null;
        for (String[] g : groups) {
            List<Media> items = filter(g[1]);
            if (items.isEmpty()) continue;
            if (r == null || r.getChildCount() == 2) { r = Ui.row(this); r.setGravity(Gravity.TOP); rows.add(r); }
            View c = card(g[0], items.size(), items.get(0));
            c.setOnClickListener(v -> open(g[1], g[0]));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
            lp.setMargins(Ui.dp(this, 12), Ui.dp(this, 12), 0, 0);
            r.addView(c, lp);
        }
        if (rows.isEmpty()) heading(rows, "Nothing here yet");
    }

    private void menu(List<View> rows) {
        smart(rows, R.drawable.ic_video, "Videos", "videos");
        smart(rows, R.drawable.ic_heart, "Favourites", "fav");
        smart(rows, R.drawable.ic_clock, "Recent", "recent");
        item(rows, R.drawable.ic_lock, "Private album", "", () -> startActivity(new Intent(this, PrivateActivity.class)));
        item(rows, R.drawable.ic_trash, "Recycle bin", "" + trash.size(), () -> open("trash", "Recycle bin"));
        heading(rows, "Settings");
        item(rows, R.drawable.ic_eye, "Hidden folders", "" + hidden().size(), () -> Lock.unlock(this, this::showHidden, () -> { }));
        boolean bio = Lock.prefs(this).getBoolean("bio", true);
        item(rows, R.drawable.ic_finger, "Fingerprint unlock", bio ? "On" : "Off", () -> Lock.unlock(this, () -> {
            Lock.prefs(this).edit().putBoolean("bio", !bio).apply();
            draw();
        }, () -> { }));
        TextView note = Ui.text(this, "This app has no internet permission.", 12, 0xFF8C857C);
        note.setPadding(Ui.dp(this, 18), Ui.dp(this, 12), 0, Ui.dp(this, 12));
        rows.add(note);
    }

    private void showHidden() {
        String[] paths = hidden().toArray(new String[0]);
        if (paths.length == 0) { Ui.toast(this, "No hidden folders. Long-press an album to hide it."); return; }
        new AlertDialog.Builder(this).setTitle("Tap to unhide").setItems(paths, (d, i) -> {
            Set<String> h = hidden();
            h.remove(paths[i]);
            Lock.prefs(this).edit().putStringSet("hidden", h).apply();
            draw();
        }).show();
    }

    private void search() {
        EditText e = new EditText(this);
        e.setHint("Name, album, month or year");
        new AlertDialog.Builder(this).setTitle("Search").setView(e).setPositiveButton("Search", (d, w) -> {
            query = e.getText().toString().trim();
            open("search", "“" + query + "”");
        }).show();
    }

    // ---------- multi-select actions ----------

    private List<Uri> uris() {
        List<Uri> u = new ArrayList<>();
        for (Media m : selected.values()) u.add(m.uri());
        return u;
    }

    private void ask(PendingIntent p, int code, Runnable ok) {
        afterChange = ok;
        try { startIntentSenderForResult(p.getIntentSender(), code, null, 0, 0, 0); }
        catch (IntentSender.SendIntentException e) { Ui.toast(this, "Could not complete"); }
    }

    private View actions() {
        LinearLayout bar = Ui.row(this);
        ContentResolver r = getContentResolver();
        if ("trash".equals(page)) {
            bar.addView(Ui.button(this, "Restore", DARK, v -> ask(MediaStore.createTrashRequest(r, uris(), false), REQ_CHANGE, null)), Ui.weight());
            bar.addView(Ui.button(this, "Delete forever", 0xFFB00020, v -> ask(MediaStore.createDeleteRequest(r, uris()), REQ_CHANGE, null)), Ui.weight());
            return bar;
        }
        bar.addView(Ui.button(this, "Share", DARK, v -> share()), Ui.weight());
        bar.addView(Ui.button(this, "Favourite", DARK, v -> ask(MediaStore.createFavoriteRequest(r, uris(), true), REQ_CHANGE, null)), Ui.weight());
        bar.addView(Ui.button(this, "Move", DARK, v -> move()), Ui.weight());
        bar.addView(Ui.button(this, "Slideshow", DARK, v -> {
            current = new ArrayList<>(selected.values());
            startActivity(new Intent(this, ViewerActivity.class).putExtra("slideshow", true));
        }), Ui.weight());
        bar.addView(Ui.button(this, "🔒 Private", DARK, v -> {
            if (Lock.hasPin(this)) toPrivate();
            else Lock.unlock(this, this::toPrivate, () -> { });
        }), Ui.weight());
        bar.addView(Ui.button(this, "Delete", 0xFFB00020, v -> ask(MediaStore.createTrashRequest(r, uris(), true), REQ_CHANGE, null)), Ui.weight());
        return bar;
    }

    private void share() {
        ArrayList<Uri> u = new ArrayList<>(uris());
        Intent i = new Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*")
                .putParcelableArrayListExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        ClipData clip = ClipData.newRawUri("", u.get(0));
        for (int k = 1; k < u.size(); k++) clip.addItem(new ClipData.Item(u.get(k)));
        i.setClipData(clip);
        startActivity(Intent.createChooser(i, "Share"));
    }

    private void move() {
        EditText e = new EditText(this);
        e.setHint("Album name (new or existing)");
        new AlertDialog.Builder(this).setTitle("Move to album").setView(e).setPositiveButton("Move", (d, w) -> {
            String name = e.getText().toString().replaceAll("[\\\\/:*?\"<>|.]", "").trim();
            if (name.isEmpty()) return;
            List<Media> items = new ArrayList<>(selected.values());
            ask(MediaStore.createWriteRequest(getContentResolver(), uris()), REQ_CHANGE, () -> {
                int failed = 0;
                for (Media m : items) {
                    ContentValues v = new ContentValues();
                    v.put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/" + name + "/");
                    try { getContentResolver().update(m.uri(), v, null, null); }
                    catch (Exception ex) { failed++; }
                }
                if (failed > 0) Ui.toast(this, failed + " could not be moved");
                reload();
            });
        }).show();
    }

    private void toPrivate() {
        if (busy) return;
        busy = true;
        List<Media> items = new ArrayList<>(selected.values());
        Ui.toast(this, "Encrypting " + items.size() + " item(s)…");
        io.execute(() -> {
            List<String> ids = new ArrayList<>();
            List<Uri> done = new ArrayList<>();
            for (Media m : items) {
                try { ids.add(Vault.add(this, m)); done.add(m.uri()); }
                catch (Exception ignored) { }
            }
            runOnUiThread(() -> {
                busy = false;
                if (done.size() < items.size()) Ui.toast(this, (items.size() - done.size()) + " failed and were left as they are");
                if (done.isEmpty()) return;
                vaultPending = ids;
                ask(MediaStore.createDeleteRequest(getContentResolver(), done), REQ_PRIVATE, null);
            });
        });
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        boolean ok = result == RESULT_OK;
        if (code == REQ_PRIVATE && vaultPending != null) {
            // Originals kept? Then drop the private copies so nothing is duplicated.
            if (!ok) for (String id : vaultPending) Vault.remove(this, id);
            vaultPending = null;
        }
        if (ok && afterChange != null) afterChange.run();
        afterChange = null;
        if (ok) selected.clear();
        reload();
    }
}
