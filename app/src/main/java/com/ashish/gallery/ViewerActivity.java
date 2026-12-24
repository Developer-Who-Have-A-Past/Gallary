package com.ashish.gallery;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.Intent;
import android.graphics.ImageDecoder;
import android.graphics.drawable.AnimatedImageDrawable;
import android.graphics.drawable.Drawable;
import android.media.ExifInterface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.provider.MediaStore;
import android.text.format.DateFormat;
import android.text.format.Formatter;
import android.view.View;
import android.view.WindowManager;
import android.widget.*;
import java.io.InputStream;
import java.util.*;

public class ViewerActivity extends Activity implements ZoomImageView.Listener {
    private List<Media> items;
    private int i;
    private boolean slideshow;
    private ZoomImageView image;
    private VideoView video;
    private LinearLayout root, top, bottom, film;
    private HorizontalScrollView filmScroll;
    private ImageView fav;
    private static final int DARK = 0xFF2B2118, LIGHT = 0xFFFDFCFB;
    private final Handler timer = new Handler(Looper.getMainLooper());
    private final Runnable advance = () -> { if (!items.isEmpty()) { i = (i + 1) % items.size(); show(); } };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        items = new ArrayList<>(MainActivity.current);
        i = getIntent().getIntExtra("i", 0);
        slideshow = getIntent().getBooleanExtra("slideshow", false);
        if (items.isEmpty()) { finish(); return; }

        root = Ui.column(this);
        root.setBackgroundColor(LIGHT);
        top = Ui.row(this);
        top.setPadding(Ui.dp(this, 10), Ui.dp(this, 6), Ui.dp(this, 10), Ui.dp(this, 6));
        top.addView(pill(Ui.iconButton(this, R.drawable.ic_back, DARK, "Back", v -> finish())));
        top.addView(new View(this), Ui.spacer());
        LinearLayout tools = Ui.row(this);
        tools.addView(Ui.iconButton(this, R.drawable.ic_play, DARK, "Slideshow", v -> { slideshow = true; show(); }));
        tools.addView(Ui.iconButton(this, R.drawable.ic_more, DARK, "More options", this::overflow));
        top.addView(pill(tools));
        root.addView(top);
        FrameLayout stage = new FrameLayout(this);
        image = new ZoomImageView(this, this);
        video = new VideoView(this);
        stage.addView(image, -1, -1);
        stage.addView(video, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        root.addView(stage, Ui.fill());

        bottom = Ui.column(this);
        bottom.setFitsSystemWindows(false);
        bottom.setGravity(Gravity.CENTER_HORIZONTAL);
        film = Ui.row(this);
        film.setGravity(Gravity.CENTER);
        filmScroll = Ui.scroll(this, film);
        bottom.addView(filmScroll);
        LinearLayout bar = Ui.row(this);
        fav = Ui.iconButton(this, R.drawable.ic_heart, DARK, "Favourite", v -> favourite());
        bar.addView(fav, Ui.weight());
        bar.addView(Ui.iconButton(this, R.drawable.ic_pencil, DARK, "Edit", v -> {
            Media m = items.get(i);
            startActivity(new Intent(this, m.video ? TrimActivity.class : EditorActivity.class)
                    .setData(m.uri()).putExtra("path", m.path).putExtra("name", m.name));
        }), Ui.weight());
        bar.addView(Ui.iconButton(this, R.drawable.ic_info, DARK, "Details", v -> info()), Ui.weight());
        bar.addView(Ui.iconButton(this, R.drawable.ic_share, DARK, "Share", v -> {
            Media m = items.get(i);
            Intent send = new Intent(Intent.ACTION_SEND).setType(m.mime).putExtra(Intent.EXTRA_STREAM, m.uri())
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(send, "Share"));
        }), Ui.weight());
        bar.addView(Ui.iconButton(this, R.drawable.ic_trash, DARK, "Delete", v -> request(
                MediaStore.createTrashRequest(getContentResolver(), List.of(items.get(i).uri()), true), 1)), Ui.weight());
        pill(bar);
        LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(-1, -2);
        at.setMargins(Ui.dp(this, 24), Ui.dp(this, 6), Ui.dp(this, 24), Ui.dp(this, 10));
        bottom.addView(bar, at);
        root.addView(bottom);
        setContentView(root);
        show();
    }

    private <T extends View> T pill(T v) {
        v.setBackground(Ui.round(this, 0xFFFFFFFF, 30));
        v.setElevation(Ui.dp(this, 3));
        return v;
    }

    private void overflow(View anchor) {
        Media m = items.get(i);
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add("Set as wallpaper / use as");
        menu.getMenu().add("Open with");
        menu.setOnMenuItemClickListener(x -> {
            String action = x.getTitle().toString().equals("Open with") ? Intent.ACTION_VIEW : Intent.ACTION_ATTACH_DATA;
            Intent out = new Intent(action).setDataAndType(m.uri(), m.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(out, x.getTitle()));
            return true;
        });
        menu.show();
    }

    private void strip() {
        film.removeAllViews();
        View selected = null;
        for (int k = Math.max(0, i - 12); k < Math.min(items.size(), i + 13); k++) {
            int index = k;
            ImageView t = new ImageView(this);
            t.setScaleType(ImageView.ScaleType.CENTER_CROP);
            Thumbs.into(t, items.get(k));
            t.setOnClickListener(v -> { i = index; show(); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(this, k == i ? 40 : 30), Ui.dp(this, k == i ? 52 : 44));
            lp.setMargins(2, 0, 2, 0);
            film.addView(t, lp);
            if (k == i) selected = t;
        }
        View mid = selected;
        filmScroll.post(() -> { if (mid != null) filmScroll.scrollTo(mid.getLeft() - (filmScroll.getWidth() - mid.getWidth()) / 2, 0); });
    }

    /** White with controls, or black full screen. */
    private void chrome(boolean on) {
        top.setVisibility(on ? View.VISIBLE : View.INVISIBLE);
        bottom.setVisibility(on ? View.VISIBLE : View.INVISIBLE);
        root.setBackgroundColor(on ? LIGHT : 0xFF000000);
    }

    private void show() {
        timer.removeCallbacks(advance);
        Media m = items.get(i);
        fav.setImageResource(m.favourite ? R.drawable.ic_heart_fill : R.drawable.ic_heart);
        chrome(!slideshow);
        strip();
        if (slideshow) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        video.stopPlayback();
        video.setVisibility(m.video ? View.VISIBLE : View.GONE);
        image.setVisibility(m.video ? View.GONE : View.VISIBLE);
        image.setImageDrawable(null);
        if (m.video) {
            MediaController mc = new MediaController(this);
            mc.setAnchorView(video);
            video.setMediaController(mc);
            video.setOnCompletionListener(p -> { if (slideshow) advance.run(); });
            video.setOnClickListener(v -> stopSlideshow());
            video.setVideoURI(m.uri());
            if (slideshow || Lock.prefs(this).getBoolean("autoplay", true)) video.start(); else video.seekTo(1);
            return;
        }
        new Thread(() -> {
            try {
                Drawable d = ImageDecoder.decodeDrawable(ImageDecoder.createSource(getContentResolver(), m.uri()), (dec, inf, src) -> {
                    int big = Math.max(inf.getSize().getWidth(), inf.getSize().getHeight());
                    if (big > 4096) dec.setTargetSampleSize((big + 4095) / 4096);
                });
                runOnUiThread(() -> {
                    if (isDestroyed() || i >= items.size() || items.get(i) != m) return;
                    image.setImageDrawable(d);
                    if (d instanceof AnimatedImageDrawable) ((AnimatedImageDrawable) d).start();
                    if (slideshow) { timer.removeCallbacks(advance); timer.postDelayed(advance, 3000); }
                });
            } catch (Exception e) {
                runOnUiThread(() -> Ui.toast(this, "Cannot open this image"));
            }
        }).start();
    }

    private void stopSlideshow() {
        if (!slideshow) return;
        slideshow = false;
        timer.removeCallbacks(advance);
        chrome(true);
    }

    @Override public void swipe(int dir) {
        int n = i + dir;
        if (n >= 0 && n < items.size()) { i = n; show(); }
    }

    @Override public void tap() {
        if (slideshow) { stopSlideshow(); return; }
        chrome(top.getVisibility() != View.VISIBLE);
    }

    @Override protected void onPause() { super.onPause(); stopSlideshow(); video.pause(); }

    private void request(PendingIntent p, int code) {
        try { startIntentSenderForResult(p.getIntentSender(), code, null, 0, 0, 0); }
        catch (Exception e) { Ui.toast(this, "Could not complete"); }
    }

    private void favourite() {
        Media m = items.get(i);
        request(MediaStore.createFavoriteRequest(getContentResolver(), List.of(m.uri()), !m.favourite), 2);
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        if (result != RESULT_OK) return;
        if (code == 2) { items.get(i).favourite = !items.get(i).favourite; fav.setImageResource(items.get(i).favourite ? R.drawable.ic_heart_fill : R.drawable.ic_heart); return; }
        items.remove(i);
        if (items.isEmpty()) { finish(); return; }
        i = Math.min(i, items.size() - 1);
        show();
    }

    private void info() {
        Media m = items.get(i);
        StringBuilder s = new StringBuilder(m.name)
                .append("\n").append(DateFormat.format("d MMM yyyy, h:mm a", m.taken))
                .append("\n").append(m.width).append(" × ").append(m.height)
                .append("\n").append(Formatter.formatFileSize(this, m.size))
                .append("\nFolder: ").append(m.path);
        if (!m.video) try (InputStream in = getContentResolver().openInputStream(m.uri())) {
            ExifInterface x = new ExifInterface(in);
            String model = x.getAttribute(ExifInterface.TAG_MODEL);
            if (model != null) s.append("\nCamera: ").append(model);
        } catch (Exception ignored) { }
        new AlertDialog.Builder(this).setTitle("Details").setMessage(s).setPositiveButton("OK", null).show();
    }
}
