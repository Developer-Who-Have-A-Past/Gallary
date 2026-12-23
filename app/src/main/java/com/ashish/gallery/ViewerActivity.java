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
    private LinearLayout top, bottom;
    private TextView fav;
    private final Handler timer = new Handler(Looper.getMainLooper());
    private final Runnable advance = () -> { if (!items.isEmpty()) { i = (i + 1) % items.size(); show(); } };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        items = new ArrayList<>(MainActivity.current);
        i = getIntent().getIntExtra("i", 0);
        slideshow = getIntent().getBooleanExtra("slideshow", false);
        if (items.isEmpty()) { finish(); return; }

        LinearLayout root = Ui.column(this);
        top = Ui.row(this);
        top.addView(Ui.button(this, "‹", -1, v -> finish()));
        top.addView(new View(this), Ui.weight());
        top.addView(Ui.button(this, "Slideshow", -1, v -> { slideshow = true; show(); }));
        root.addView(top);
        FrameLayout stage = new FrameLayout(this);
        image = new ZoomImageView(this, this);
        video = new VideoView(this);
        stage.addView(image, -1, -1);
        stage.addView(video, new FrameLayout.LayoutParams(-1, -1, android.view.Gravity.CENTER));
        root.addView(stage, Ui.fill());
        bottom = Ui.row(this);
        fav = Ui.button(this, "♡", -1, v -> favourite());
        bottom.addView(fav, Ui.weight());
        bottom.addView(Ui.button(this, "Edit", -1, v -> {
            Media m = items.get(i);
            startActivity(new Intent(this, m.video ? TrimActivity.class : EditorActivity.class)
                    .setData(m.uri()).putExtra("path", m.path).putExtra("name", m.name));
        }), Ui.weight());
        bottom.addView(Ui.button(this, "Info", -1, v -> info()), Ui.weight());
        bottom.addView(Ui.button(this, "Share", -1, v -> {
            Media m = items.get(i);
            Intent s = new Intent(Intent.ACTION_SEND).setType(m.mime).putExtra(Intent.EXTRA_STREAM, m.uri())
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(s, "Share"));
        }), Ui.weight());
        bottom.addView(Ui.button(this, "Delete", -1, v -> request(
                MediaStore.createTrashRequest(getContentResolver(), List.of(items.get(i).uri()), true), 1)), Ui.weight());
        root.addView(bottom);
        setContentView(root);
        show();
    }

    private void show() {
        timer.removeCallbacks(advance);
        Media m = items.get(i);
        fav.setText(m.favourite ? "♥" : "♡");
        top.setVisibility(slideshow ? View.INVISIBLE : View.VISIBLE);
        bottom.setVisibility(slideshow ? View.INVISIBLE : View.VISIBLE);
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
            video.start();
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
        top.setVisibility(View.VISIBLE);
        bottom.setVisibility(View.VISIBLE);
    }

    @Override public void swipe(int dir) {
        int n = i + dir;
        if (n >= 0 && n < items.size()) { i = n; show(); }
    }

    @Override public void tap() {
        if (slideshow) { stopSlideshow(); return; }
        int v = top.getVisibility() == View.VISIBLE ? View.INVISIBLE : View.VISIBLE;
        top.setVisibility(v);
        bottom.setVisibility(v);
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
        if (code == 2) { items.get(i).favourite = !items.get(i).favourite; fav.setText(items.get(i).favourite ? "♥" : "♡"); return; }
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
