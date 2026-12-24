package com.ashish.gallery;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.app.PendingIntent;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.provider.Settings;
import android.text.format.DateFormat;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;

/** Pictures / Albums / Collections tabs, the Menu sheet, and the pages they open. */
public class MainActivity extends Activity {
    static List<Media> current = new ArrayList<>(); // list shown by the viewer
    private static final int DARK = 0xFF2B2118, ACCENT = 0xFF4A3424, GREY = 0xFF8C857C, GOLD = 0xFFD4A05A;
    private static final int REQ_CHANGE = 1, REQ_PRIVATE = 2;

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private List<Media> all = new ArrayList<>(), trash = new ArrayList<>();
    private final LinkedHashMap<Long, Media> selected = new LinkedHashMap<>();
    private final Deque<String[]> stack = new ArrayDeque<>(); // earlier pages
    private String tab = "Pictures", page = null, pageTitle, query = "";
    private boolean selecting, busy;
    private LinearLayout root;
    private ListView list;
    private Runnable afterChange;
    private List<String> vaultPending;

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

    private boolean pref(String key, boolean def) { return Lock.prefs(this).getBoolean(key, def); }

    private Set<String> set(String key) { return new HashSet<>(Lock.prefs(this).getStringSet(key, new HashSet<>())); }

    private void saveSet(String key, Set<String> s) { Lock.prefs(this).edit().putStringSet(key, s).apply(); }

    private List<Media> visible() {
        Set<String> h = set("hidden");
        List<Media> out = new ArrayList<>();
        for (Media m : all) if (!h.contains(m.path)) out.add(m);
        return out;
    }

    private String albumKey(Media m) { return pref("merge", true) ? "n:" + m.album : m.path; }

    private static boolean has(String s, String... words) {
        for (String w : words) if (s.contains(w)) return true;
        return false;
    }

    private List<Media> filter(String key) {
        if ("trash".equals(key)) return trash;
        List<Media> out = new ArrayList<>();
        long week = System.currentTimeMillis() - 7L * 24 * 3600 * 1000;
        String q = query.toLowerCase();
        for (Media m : visible()) {
            String name = m.name.toLowerCase();
            boolean shot = name.contains("screenshot") || m.path.contains("Screenshot");
            boolean ok;
            if (key == null) ok = true;
            else if (key.equals("videos")) ok = m.video;
            else if (key.equals("fav")) ok = m.favourite;
            else if (key.equals("recent")) ok = m.taken > week;
            else if (key.equals("shots")) ok = shot;
            else if (key.equals("social")) ok = shot && has(name, "instagram", "facebook", "twitter", "youtube", "linkedin", "snapchat", "reddit");
            else if (key.equals("chats")) ok = shot && has(name, "whatsapp", "telegram", "messag", "messenger", "discord");
            else if (key.equals("shopping")) ok = shot && has(name, "amazon", "flipkart", "myntra", "meesho", "ajio");
            else if (key.equals("gif")) ok = m.mime.equals("image/gif") || m.path.contains("Animated Gifs");
            else if (key.equals("selfie")) ok = has(name, "selfie") || has(m.path.toLowerCase(), "selfie");
            else if (key.equals("pano")) ok = !m.video && m.height > 0 && m.width >= 2 * m.height && !shot;
            else if (key.equals("burst")) ok = has(name, "burst");
            else if (key.equals("motion")) ok = name.startsWith("mvimg") || name.contains(".mp.");
            else if (key.equals("search")) ok = (m.name + " " + m.album + " " + DateFormat.format("d MMMM yyyy", m.taken)).toLowerCase().contains(q);
            else if (key.startsWith("n:")) ok = m.album.equals(key.substring(2));
            else ok = m.path.equals(key);
            if (ok) out.add(m);
        }
        return out;
    }

    // ---------- navigation ----------

    private void open(String key, String title) {
        stack.push(new String[]{page, pageTitle});
        page = key;
        pageTitle = title;
        clearSelection();
        list = null;
        draw();
    }

    private void clearSelection() { selected.clear(); selecting = false; }

    @Override public void onBackPressed() {
        if (selecting || !selected.isEmpty()) { clearSelection(); draw(); }
        else if (!stack.isEmpty()) {
            String[] last = stack.pop();
            page = last[0];
            pageTitle = last[1];
            list = null;
            draw();
        } else super.onBackPressed();
    }

    // ---------- screen ----------

    private void draw() {
        int pos = list == null ? 0 : list.getFirstVisiblePosition();
        int offset = list == null || list.getChildCount() == 0 ? 0 : list.getChildAt(0).getTop() - list.getPaddingTop();
        root.removeAllViews();
        root.addView(header());

        FrameLayout body = new FrameLayout(this);
        list = new ListView(this);
        list.setDivider(null);
        list.setSelector(new ColorDrawable(0));
        list.setClipToPadding(false);
        list.setPadding(0, 0, 0, Ui.dp(this, page == null ? 90 : 8));
        List<View> rows = new ArrayList<>();
        if (page == null && tab.equals("Pictures")) grid(visible(), true);
        else if (page == null && tab.equals("Albums")) { essential(rows); show(rows); }
        else if (page == null) { collections(rows); show(rows); }
        else if (page.equals("albums")) { allAlbums(rows); show(rows); }
        else if (page.equals("types")) { shotTypes(rows); show(rows); }
        else if (page.equals("settings")) { settings(rows); show(rows); }
        else grid(filter(page), page.startsWith("n:") || page.contains("/") || page.equals("search"));
        list.setSelectionFromTop(pos, offset);
        body.addView(list, -1, -1);

        ImageView up = Ui.iconButton(this, R.drawable.ic_up, DARK, "Back to top", v -> list.setSelection(0));
        up.setBackground(Ui.round(this, 0xF2FFFFFF, 24));
        up.setElevation(Ui.dp(this, 4));
        up.setVisibility(View.GONE);
        FrameLayout.LayoutParams upAt = new FrameLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44), Gravity.BOTTOM | Gravity.END);
        upAt.setMargins(0, 0, Ui.dp(this, 14), Ui.dp(this, page == null ? 92 : 16));
        body.addView(up, upAt);
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            public void onScrollStateChanged(AbsListView v, int s) { }
            public void onScroll(AbsListView v, int first, int count, int total) { up.setVisibility(first > 4 ? View.VISIBLE : View.GONE); }
        });

        boolean choosing = selecting || !selected.isEmpty();
        if (page == null && !choosing) {
            FrameLayout.LayoutParams at = new FrameLayout.LayoutParams(-1, Ui.dp(this, 66), Gravity.BOTTOM);
            at.setMargins(Ui.dp(this, 28), 0, Ui.dp(this, 28), Ui.dp(this, 10));
            body.addView(nav(), at);
        }
        root.addView(body, Ui.fill());
        if (choosing) root.addView(Ui.scroll(this, actions()));
    }

    private View header() {
        LinearLayout top = Ui.row(this);
        top.setPadding(Ui.dp(this, 6), Ui.dp(this, page == null ? 20 : 8), Ui.dp(this, 6), Ui.dp(this, 6));
        if (selecting || !selected.isEmpty()) {
            top.addView(Ui.button(this, "✕", DARK, v -> onBackPressed()));
            top.addView(Ui.text(this, selected.size() + " selected", 20, DARK), Ui.weight());
            top.addView(Ui.button(this, "All", DARK, v -> {
                for (Media m : page == null ? visible() : filter(page)) selected.put(m.id, m);
                draw();
            }));
            return top;
        }
        LinearLayout titles = Ui.column(this);
        titles.setFitsSystemWindows(false);
        if (page != null) {
            top.addView(Ui.iconButton(this, R.drawable.ic_back, DARK, "Back", v -> onBackPressed()));
            TextView t = Ui.text(this, pageTitle, 20, ACCENT);
            t.getPaint().setFakeBoldText(true);
            titles.addView(t);
            if (!page.equals("albums") && !page.equals("types") && !page.equals("settings")) {
                int pictures = 0, videos = 0;
                for (Media m : filter(page)) if (m.video) videos++; else pictures++;
                titles.addView(Ui.text(this, pictures + " images " + videos + " videos", 12, GREY));
            }
        }
        top.addView(titles, Ui.weight());
        if ("settings".equals(page)) return top;
        if (page == null && tab.equals("Albums")) top.addView(Ui.iconButton(this, R.drawable.ic_plus, DARK, "New album", v -> newAlbum()));
        top.addView(Ui.iconButton(this, R.drawable.ic_search, DARK, "Search", v -> search()));
        if ("trash".equals(page)) top.addView(Ui.button(this, "Select", DARK, v -> { selecting = true; draw(); }));
        else top.addView(Ui.iconButton(this, R.drawable.ic_more, DARK, "More options", this::overflow));
        return top;
    }

    private void overflow(View anchor) {
        PopupMenu m = new PopupMenu(this, anchor);
        m.getMenu().add("Select");
        m.getMenu().add("Slideshow");
        m.getMenu().add("Settings");
        m.setOnMenuItemClickListener(i -> {
            String t = i.getTitle().toString();
            if (t.equals("Select")) {
                if (page == null && !tab.equals("Pictures")) tab = "Pictures";
                selecting = true;
                list = null;
                draw();
            } else if (t.equals("Settings")) open("settings", "Gallery settings");
            else slideshow(page == null || page.equals("albums") || page.equals("types") ? visible() : filter(page));
            return true;
        });
        m.show();
    }

    private void slideshow(List<Media> items) {
        if (items.isEmpty()) return;
        current = items;
        startActivity(new Intent(this, ViewerActivity.class).putExtra("slideshow", true));
    }

    private View nav() {
        LinearLayout nav = Ui.row(this);
        nav.setBackground(Ui.round(this, 0xF7FFFFFF, 33));
        nav.setElevation(Ui.dp(this, 6));
        nav.setPadding(Ui.dp(this, 6), Ui.dp(this, 5), Ui.dp(this, 6), Ui.dp(this, 5));
        String[] names = {"Pictures", "Albums", "Collections", "Menu"};
        int[] icons = {R.drawable.ic_pictures, R.drawable.ic_albums, R.drawable.ic_collections, R.drawable.ic_menu};
        for (int k = 0; k < names.length; k++) {
            String t = names[k];
            boolean on = t.equals(tab);
            TextView b = Ui.button(this, t, on ? DARK : GREY, v -> {
                if (t.equals("Menu")) { sheet(); return; }
                tab = t;
                list = null;
                draw();
            });
            b.setTextSize(11);
            b.setSingleLine(true);
            b.setPadding(0, Ui.dp(this, 7), 0, Ui.dp(this, 5));
            Ui.icon(b, icons[k], on ? DARK : GREY, 1);
            if (on) b.setBackground(Ui.round(this, 0xFFE9E5DF, 28));
            nav.addView(b, Ui.weight());
        }
        return nav;
    }

    /** The pop-up menu with round icons. */
    private void sheet() {
        Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = Ui.column(this);
        box.setFitsSystemWindows(false);
        box.setBackground(Ui.round(this, 0xFFFFFFFF, 28));
        box.setPadding(Ui.dp(this, 6), Ui.dp(this, 14), Ui.dp(this, 6), Ui.dp(this, 14));
        String[] names = {"Videos", "Favourites", "Recent", "Shot types", "Private album", "Recycle bin", "Settings", "Hidden"};
        int[] icons = {R.drawable.ic_video, R.drawable.ic_heart, R.drawable.ic_clock, R.drawable.ic_camera,
                R.drawable.ic_lock, R.drawable.ic_trash, R.drawable.ic_gear, R.drawable.ic_eye};
        Runnable[] runs = {
                () -> open("videos", "Videos"), () -> open("fav", "Favourites"), () -> open("recent", "Recent"),
                () -> open("types", "Shot types"), () -> startActivity(new Intent(this, PrivateActivity.class)),
                () -> open("trash", "Recycle bin"), () -> open("settings", "Gallery settings"),
                () -> Lock.unlock(this, this::showHidden, () -> { })};
        LinearLayout row = null;
        for (int k = 0; k < names.length; k++) {
            if (k % 4 == 0) { row = Ui.row(this); box.addView(row); }
            LinearLayout cell = Ui.column(this);
            cell.setFitsSystemWindows(false);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            cell.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
            ImageView icon = Ui.iconButton(this, icons[k], DARK, names[k], null);
            icon.setClickable(false);
            icon.setBackground(Ui.round(this, 0xFFEDEAE6, 24));
            cell.addView(icon, new LinearLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48)));
            TextView label = Ui.text(this, names[k], 12, DARK);
            label.setPadding(0, Ui.dp(this, 6), 0, 0);
            label.setGravity(Gravity.CENTER);
            cell.addView(label);
            Runnable run = runs[k];
            cell.setOnClickListener(v -> { d.dismiss(); run.run(); });
            row.addView(cell, Ui.weight());
        }
        d.setContentView(box);
        Window w = d.getWindow();
        w.setBackgroundDrawable(new ColorDrawable(0));
        w.setGravity(Gravity.BOTTOM);
        d.show();
        w.setLayout(getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 20), -2);
        WindowManager.LayoutParams lp = w.getAttributes();
        lp.y = Ui.dp(this, 12);
        w.setAttributes(lp);
    }

    // ---------- lists ----------

    private void show(List<View> rows) {
        list.setAdapter(new BaseAdapter() {
            public int getCount() { return rows.size(); }
            public Object getItem(int i) { return i; }
            public long getItemId(int i) { return i; }
            public int getItemViewType(int i) { return IGNORE_ITEM_VIEW_TYPE; }
            public View getView(int i, View old, ViewGroup p) { return rows.get(i); }
        });
    }

    private String day(long t) {
        String d = DateFormat.format("d MMM yyyy", t).toString();
        if (d.equals(DateFormat.format("d MMM yyyy", System.currentTimeMillis()).toString())) return "Today";
        boolean thisYear = DateFormat.format("yyyy", t).toString().equals(DateFormat.format("yyyy", System.currentTimeMillis()).toString());
        return thisYear ? DateFormat.format("d MMM", t).toString() : d;
    }

    /** Rows of thumbnails, optionally under date headings. */
    private void grid(List<Media> items, boolean dates) {
        boolean isTrash = "trash".equals(page);
        int cols = Math.max(3, getResources().getConfiguration().screenWidthDp / 110);
        int cell = getResources().getDisplayMetrics().widthPixels / cols;
        List<Object> rows = new ArrayList<>();
        if (isTrash) rows.add("Deleted items are removed permanently after about 30 days.");
        String day = null;
        List<Media> line = null;
        for (Media m : items) {
            if (dates) {
                String d = day(m.taken);
                if (!d.equals(day)) { day = d; rows.add(d); line = null; }
            }
            if (line == null || line.size() == cols) { line = new ArrayList<>(); rows.add(line); }
            line.add(m);
        }
        if (items.isEmpty()) rows.add("Nothing here yet");
        list.setAdapter(new BaseAdapter() {
            public int getCount() { return rows.size(); }
            public Object getItem(int i) { return rows.get(i); }
            public long getItemId(int i) { return i; }
            public int getViewTypeCount() { return 2; }
            public int getItemViewType(int i) { return rows.get(i) instanceof String ? 0 : 1; }
            public View getView(int i, View old, ViewGroup p) {
                Object o = rows.get(i);
                if (o instanceof String) {
                    TextView t = old != null ? (TextView) old : Ui.text(MainActivity.this, "", 14, ACCENT);
                    t.setPadding(Ui.dp(MainActivity.this, 12), Ui.dp(MainActivity.this, 14), Ui.dp(MainActivity.this, 12), Ui.dp(MainActivity.this, 8));
                    t.setText((String) o);
                    return t;
                }
                LinearLayout r = old != null ? (LinearLayout) old : Ui.row(MainActivity.this);
                while (r.getChildCount() < cols) {
                    FrameLayout f = new FrameLayout(MainActivity.this);
                    ImageView img = new ImageView(MainActivity.this);
                    img.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    f.setPadding(1, 1, 1, 1);
                    f.addView(img, -1, -1);
                    TextView badge = Ui.text(MainActivity.this, "", 11, 0xFFFFFFFF);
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
                    String text = (sel ? "✔ " : "") + (m.favourite ? "♥ " : "") + (m.video ? "▶ " + time(m.duration) : "");
                    if (isTrash && m.expires > 0) text += "  " + Math.max(0, (m.expires - System.currentTimeMillis()) / 86400000L) + " days";
                    ((TextView) f.getChildAt(1)).setText(text);
                    f.setOnClickListener(v -> {
                        if (selecting || !selected.isEmpty() || isTrash) toggle(m);
                        else view(items, m);
                    });
                    f.setOnLongClickListener(v -> { toggle(m); return true; });
                }
                return r;
            }
        });
    }

    private void view(List<Media> items, Media m) {
        if (m.video && pref("external", false)) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(m.uri(), m.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
                return;
            } catch (ActivityNotFoundException ignored) { }
        }
        current = items;
        startActivity(new Intent(this, ViewerActivity.class).putExtra("i", items.indexOf(m)));
    }

    static String time(long ms) { return String.format(Locale.US, "%d:%02d", ms / 60000, ms / 1000 % 60); }

    private void toggle(Media m) {
        if (selected.remove(m.id) == null) selected.put(m.id, m);
        draw();
    }

    private void heading(List<View> rows, String s, Runnable more) {
        LinearLayout r = Ui.row(this);
        r.setPadding(Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 2));
        TextView t = Ui.text(this, s, 15, ACCENT);
        t.getPaint().setFakeBoldText(true);
        r.addView(t, Ui.weight());
        if (more != null) r.addView(Ui.button(this, "View all", ACCENT, v -> more.run()));
        rows.add(r);
    }

    private FrameLayout card(String title, String sub, Media cover) {
        FrameLayout f = new FrameLayout(this);
        f.setBackground(Ui.round(this, 0xFFD8D2C8, 18));
        f.setClipToOutline(true);
        ImageView img = new ImageView(this);
        img.setScaleType(ImageView.ScaleType.CENTER_CROP);
        if (cover != null) Thumbs.into(img, cover);
        f.addView(img, -1, -1);
        TextView t = Ui.text(this, title + "\n" + sub, 13, 0xFFFFFFFF);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        t.setMaxLines(2);
        t.setPadding(Ui.dp(this, 8), Ui.dp(this, 28), Ui.dp(this, 8), Ui.dp(this, 10));
        t.setShadowLayer(6, 0, 0, 0xFF000000);
        t.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0, 0xB3000000}));
        f.addView(t, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        return f;
    }

    /** Two cards per row; portrait like the reference design. */
    private void place(List<View> rows, LinearLayout[] line, View c) {
        if (line[0] == null || line[0].getChildCount() == 2) {
            line[0] = Ui.row(this);
            line[0].setGravity(Gravity.TOP);
            rows.add(line[0]);
        }
        int width = (getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 36)) / 2;
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(width, width * 6 / 5);
        lp.setMargins(Ui.dp(this, 12), Ui.dp(this, 10), 0, 0);
        line[0].addView(c, lp);
    }

    // ---------- albums ----------

    private LinkedHashMap<String, List<Media>> albums() {
        LinkedHashMap<String, List<Media>> map = new LinkedHashMap<>();
        for (Media m : visible()) map.computeIfAbsent(albumKey(m), k -> new ArrayList<>()).add(m);
        return map;
    }

    private Set<String> essentialKeys(Map<String, List<Media>> map) {
        if (Lock.prefs(this).contains("essential")) return set("essential");
        List<String> keys = new ArrayList<>(map.keySet());
        keys.sort((a, b) -> {
            boolean ca = map.get(a).get(0).album.equals("Camera"), cb = map.get(b).get(0).album.equals("Camera");
            return ca != cb ? (ca ? -1 : 1) : map.get(b).size() - map.get(a).size();
        });
        return new LinkedHashSet<>(keys.subList(0, Math.min(4, keys.size())));
    }

    private View albumCard(String key, List<Media> items) {
        String name = items.get(0).album;
        View c = card(name, "" + items.size(), items.get(0));
        c.setOnClickListener(v -> open(key, name));
        c.setOnLongClickListener(v -> {
            Set<String> ess = essentialKeys(albums());
            boolean in = ess.contains(key);
            new AlertDialog.Builder(this).setTitle(name)
                    .setItems(new String[]{in ? "Remove from Essential albums" : "Add to Essential albums", "Hide folder"}, (d, i) -> {
                        if (i == 0) {
                            if (in) ess.remove(key); else ess.add(key);
                            saveSet("essential", ess);
                            draw();
                        } else Lock.unlock(this, () -> {
                            Set<String> h = set("hidden");
                            for (Media m : items) h.add(m.path);
                            saveSet("hidden", h);
                            Ui.toast(this, "Hidden in this app only. Use Private album to lock files.");
                            draw();
                        }, () -> { });
                    }).show();
            return true;
        });
        return c;
    }

    private void essential(List<View> rows) {
        if (!pref("banner_closed", false)) rows.add(banner());
        Map<String, List<Media>> map = albums();
        boolean only = pref("essential_on", true);
        Set<String> ess = essentialKeys(map);
        heading(rows, only ? "Essential albums" : "Albums", () -> open("albums", "Albums"));
        LinearLayout[] line = {null};
        for (Map.Entry<String, List<Media>> e : map.entrySet())
            if (!only || ess.contains(e.getKey())) place(rows, line, albumCard(e.getKey(), e.getValue()));
    }

    private void allAlbums(List<View> rows) {
        LinearLayout[] line = {null};
        String[][] smart = {{"Recent", "recent"}, {"Favourites", "fav"}};
        for (String[] s : smart) {
            List<Media> items = filter(s[1]);
            View c = card(s[0], "" + items.size(), items.isEmpty() ? null : items.get(0));
            c.setOnClickListener(v -> open(s[1], s[0]));
            place(rows, line, c);
        }
        for (Map.Entry<String, List<Media>> e : albums().entrySet()) place(rows, line, albumCard(e.getKey(), e.getValue()));
    }

    private View banner() {
        LinearLayout box = Ui.column(this);
        box.setFitsSystemWindows(false);
        box.setBackground(Ui.round(this, 0xFFFFFFFF, 22));
        box.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 12));
        TextView title = Ui.text(this, "Keep your memories safe", 16, DARK);
        title.getPaint().setFakeBoldText(true);
        box.addView(title);
        box.addView(Ui.text(this, "Lock personal photos and videos in your Private album.", 13, GREY));
        LinearLayout r = Ui.row(this);
        r.setGravity(Gravity.END);
        r.addView(Ui.button(this, "Not now", GREY, v -> { Lock.prefs(this).edit().putBoolean("banner_closed", true).apply(); draw(); }));
        TextView go = Ui.button(this, "Get started", 0xFFFFFFFF, v -> startActivity(new Intent(this, PrivateActivity.class)));
        go.setBackground(Ui.round(this, 0xFF4A4A4A, 20));
        r.addView(go);
        box.addView(r);
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(Ui.dp(this, 12), Ui.dp(this, 4), Ui.dp(this, 12), 0);
        wrap.addView(box);
        return wrap;
    }

    private void newAlbum() {
        Ui.toast(this, "Select the photos, then tap Move and type the album name");
        tab = "Pictures";
        selecting = true;
        list = null;
        draw();
    }

    // ---------- collections ----------

    private View story(String title, List<Media> items, int width, int height) {
        FrameLayout c = card(title, items.size() + " items", items.get(0));
        c.setOnClickListener(v -> slideshow(items));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(width, height);
        lp.setMargins(Ui.dp(this, 12), Ui.dp(this, 8), 0, 0);
        c.setLayoutParams(lp);
        return c;
    }

    private static List<Media> sample(List<Media> in, int max) {
        if (in.size() <= max) return in;
        List<Media> out = new ArrayList<>();
        for (int i = 0; i < max; i++) out.add(in.get(i * in.size() / max));
        return out;
    }

    private void stories(List<View> rows) {
        String year = DateFormat.format("yyyy", System.currentTimeMillis()).toString();
        List<Media> best = new ArrayList<>(), photos = new ArrayList<>();
        LinkedHashMap<String, List<Media>> months = new LinkedHashMap<>();
        for (Media m : visible()) {
            if (m.video || !(m.path.startsWith("DCIM/") || m.favourite)) continue;
            months.computeIfAbsent(DateFormat.format("MMMM yyyy", m.taken).toString(), k -> new ArrayList<>()).add(m);
            if (DateFormat.format("yyyy", m.taken).toString().equals(year)) {
                photos.add(m);
                if (m.favourite) best.add(m);
            }
        }
        if (months.isEmpty()) return;
        heading(rows, "Stories", null);
        int screen = getResources().getDisplayMetrics().widthPixels;
        if (!photos.isEmpty()) {
            LinearLayout r = Ui.row(this);
            r.addView(story("Best moments of " + year, sample(best.size() >= 5 ? best : photos, 30), screen - Ui.dp(this, 24), Ui.dp(this, 230)));
            rows.add(r);
        }
        LinearLayout strip = Ui.row(this);
        int shown = 0;
        for (Map.Entry<String, List<Media>> e : months.entrySet()) {
            strip.addView(story(e.getKey(), sample(e.getValue(), 30), screen * 2 / 5, Ui.dp(this, 190)));
            if (++shown == 8) break;
        }
        strip.setPadding(0, 0, Ui.dp(this, 12), 0);
        rows.add(Ui.scroll(this, strip));
    }

    private void collections(List<View> rows) {
        if (pref("stories", true)) stories(rows);

        heading(rows, "Screenshots", () -> open("shots", "Screenshots"));
        LinearLayout box = Ui.column(this);
        box.setFitsSystemWindows(false);
        box.setBackground(Ui.round(this, 0xFFE9ECF8, 22));
        box.setPadding(Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6));
        String[][] chips = {{"All", "shots"}, {"Social media", "social"}, {"Chats", "chats"}, {"Shopping", "shopping"}};
        LinearLayout line = null;
        for (int i = 0; i < chips.length; i++) {
            if (i % 2 == 0) { line = Ui.row(this); box.addView(line); }
            String[] c = chips[i];
            TextView chip = Ui.button(this, c[0] + "  " + filter(c[1]).size(), DARK, v -> open(c[1], c[0].equals("All") ? "Screenshots" : c[0]));
            chip.setBackground(Ui.round(this, 0xFFFFFFFF, 20));
            LinearLayout.LayoutParams lp = Ui.weight();
            lp.setMargins(Ui.dp(this, 5), Ui.dp(this, 5), Ui.dp(this, 5), Ui.dp(this, 5));
            line.addView(chip, lp);
        }
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 12), 0);
        wrap.addView(box);
        rows.add(wrap);

        heading(rows, "More", null);
        LinearLayout strip = Ui.row(this);
        String[][] groups = {{"Videos", "videos"}, {"Favourites", "fav"}, {"GIFs", "gif"}, {"Panoramas", "pano"}, {"Selfies", "selfie"}};
        int side = getResources().getDisplayMetrics().widthPixels / 4;
        for (String[] g : groups) {
            List<Media> items = filter(g[1]);
            if (items.isEmpty()) continue;
            LinearLayout cell = Ui.column(this);
            cell.setFitsSystemWindows(false);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            cell.setPadding(Ui.dp(this, 10), 0, 0, 0);
            ImageView img = new ImageView(this);
            img.setScaleType(ImageView.ScaleType.CENTER_CROP);
            img.setBackground(Ui.round(this, 0xFFD8D2C8, 14));
            img.setClipToOutline(true);
            Thumbs.into(img, items.get(0));
            cell.addView(img, new LinearLayout.LayoutParams(side, side));
            cell.addView(Ui.text(this, g[0], 12, DARK));
            cell.setOnClickListener(v -> open(g[1], g[0]));
            strip.addView(cell);
        }
        rows.add(Ui.scroll(this, strip));
    }

    // ---------- shot types and settings ----------

    private void shotTypes(List<View> rows) {
        String[][] types = {{"Videos", "videos"}, {"Selfies", "selfie"}, {"Motion photos", "motion"}, {"Panoramas", "pano"},
                {"GIFs", "gif"}, {"Burst shots", "burst"}, {"Screenshots", "shots"}};
        for (String[] t : types) {
            List<Media> items = filter(t[1]);
            if (items.isEmpty()) continue;
            LinearLayout r = Ui.row(this);
            r.setPadding(Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 18), Ui.dp(this, 8));
            ImageView img = new ImageView(this);
            img.setScaleType(ImageView.ScaleType.CENTER_CROP);
            img.setBackground(Ui.round(this, 0xFFD8D2C8, 12));
            img.setClipToOutline(true);
            Thumbs.into(img, items.get(0));
            r.addView(img, new LinearLayout.LayoutParams(Ui.dp(this, 52), Ui.dp(this, 52)));
            TextView name = Ui.text(this, t[0], 16, ACCENT);
            name.setPadding(Ui.dp(this, 14), 0, 0, 0);
            r.addView(name, Ui.weight());
            r.addView(Ui.text(this, "" + items.size(), 13, GREY));
            r.setOnClickListener(v -> open(t[1], t[0]));
            rows.add(r);
        }
        if (rows.isEmpty()) heading(rows, "Nothing here yet", null);
    }

    private LinearLayout group(List<View> rows, String title) {
        if (title != null) {
            TextView t = Ui.text(this, title, 13, GREY);
            t.setPadding(Ui.dp(this, 28), Ui.dp(this, 16), 0, Ui.dp(this, 6));
            rows.add(t);
        }
        LinearLayout box = Ui.column(this);
        box.setFitsSystemWindows(false);
        box.setBackground(Ui.round(this, 0xFFFFFFFF, 22));
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 12), 0);
        wrap.addView(box);
        rows.add(wrap);
        return box;
    }

    private LinearLayout line(LinearLayout box, String title, String note, Runnable run) {
        LinearLayout r = Ui.row(this);
        r.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14));
        LinearLayout text = Ui.column(this);
        text.setFitsSystemWindows(false);
        text.addView(Ui.text(this, title, 16, DARK));
        if (note != null) text.addView(Ui.text(this, note, 12, GREY));
        r.addView(text, Ui.weight());
        if (run != null) r.setOnClickListener(v -> run.run());
        box.addView(r);
        return r;
    }

    private void toggleLine(LinearLayout box, String title, String note, String key, boolean def, boolean locked) {
        Switch s = new Switch(this);
        s.setChecked(pref(key, def));
        s.setClickable(false);
        int[][] states = {{android.R.attr.state_checked}, {}};
        s.setThumbTintList(new ColorStateList(states, new int[]{GOLD, 0xFFBBBBBB}));
        s.setTrackTintList(new ColorStateList(states, new int[]{0x80D4A05A, 0x80999999}));
        Runnable flip = () -> {
            Lock.prefs(this).edit().putBoolean(key, !pref(key, def)).apply();
            draw();
        };
        line(box, title, note, locked ? () -> Lock.unlock(this, flip, () -> { }) : flip).addView(s);
    }

    private void message(String title, String text) {
        new AlertDialog.Builder(this).setTitle(title).setMessage(text).setPositiveButton("OK", null).show();
    }

    private void settings(List<View> rows) {
        LinearLayout g = group(rows, "Viewing");
        toggleLine(g, "Auto play videos", null, "autoplay", true, false);
        toggleLine(g, "Open in video player", "Play videos in your phone's video app", "external", false, false);
        g = group(rows, "Stories");
        toggleLine(g, "Show stories", null, "stories", true, false);
        g = group(rows, "Albums");
        toggleLine(g, "Essential albums", "Show only the albums you choose on the Albums tab. Long-press an album to add or remove it.", "essential_on", true, false);
        toggleLine(g, "Merge albums", "Albums with the same name are shown as one.", "merge", true, false);
        g = group(rows, "Privacy");
        toggleLine(g, "Fingerprint unlock", null, "bio", true, true);
        line(g, "Hidden folders", "" + set("hidden").size(), () -> Lock.unlock(this, this::showHidden, () -> { }));
        line(g, "Privacy policy", null, () -> message("Privacy", "This app has no internet permission. Your photos stay on this phone."));
        line(g, "Permissions", null, () -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + getPackageName()))));
        g = group(rows, null);
        ((View) g.getParent()).setPadding(Ui.dp(this, 12), Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 16));
        line(g, "About Gallery", null, () -> message("Gallery", "Version 1.2"));
    }

    private void showHidden() {
        String[] paths = set("hidden").toArray(new String[0]);
        if (paths.length == 0) { Ui.toast(this, "No hidden folders. Long-press an album to hide it."); return; }
        new AlertDialog.Builder(this).setTitle("Tap to unhide").setItems(paths, (d, i) -> {
            Set<String> h = set("hidden");
            h.remove(paths[i]);
            saveSet("hidden", h);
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
        if (selected.isEmpty()) {
            TextView hint = Ui.text(this, "Tap items to select them", 14, DARK);
            hint.setPadding(Ui.dp(this, 16), Ui.dp(this, 16), 0, Ui.dp(this, 16));
            bar.addView(hint);
            return bar;
        }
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
        if (ok) { selected.clear(); selecting = false; }
        reload();
    }
}
