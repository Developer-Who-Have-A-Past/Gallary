package com.ashish.gallery;

import android.app.Activity;
import android.content.ContentValues;
import android.media.*;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.widget.*;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;

/** Cuts a video without re-encoding (the start snaps to the nearest keyframe). Optional mute. */
public class TrimActivity extends Activity {
    private Uri uri;
    private VideoView video;
    private SeekBar from, to;
    private TextView label;
    private CheckBox mute;
    private boolean saving;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        uri = getIntent().getData();
        LinearLayout root = Ui.column(this);
        video = new VideoView(this);
        root.addView(video, Ui.fill());
        label = Ui.text(this, "Loading…", 14, -1);
        label.setPadding(Ui.dp(this, 16), 8, 16, 8);
        root.addView(label);
        from = bar(root);
        to = bar(root);
        mute = new CheckBox(this);
        mute.setText("Mute audio");
        root.addView(mute);
        root.addView(Ui.button(this, "Save trimmed copy", 0xFFD9B36C, v -> save()));
        setContentView(root);
        video.setOnPreparedListener(p -> {
            from.setMax(p.getDuration());
            to.setMax(p.getDuration());
            to.setProgress(p.getDuration());
            show();
            video.start();
        });
        video.setVideoURI(uri);
    }

    private SeekBar bar(LinearLayout root) {
        SeekBar s = new SeekBar(this);
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onStartTrackingTouch(SeekBar b) { video.pause(); }
            public void onStopTrackingTouch(SeekBar b) { }
            public void onProgressChanged(SeekBar b, int p, boolean user) { if (user) { video.seekTo(p); show(); } }
        });
        root.addView(s);
        return s;
    }

    private void show() { label.setText("Keep " + MainActivity.time(from.getProgress()) + " to " + MainActivity.time(to.getProgress())); }

    private void save() {
        long start = from.getProgress() * 1000L, end = to.getProgress() * 1000L;
        boolean silent = mute.isChecked();
        if (saving || end - start < 1_000_000) { Ui.toast(this, "Choose at least 1 second"); return; }
        saving = true;
        Ui.toast(this, "Saving…");
        new Thread(() -> {
            Uri out = null;
            try {
                ContentValues v = new ContentValues();
                v.put(MediaStore.MediaColumns.DISPLAY_NAME, "TRIM_" + System.currentTimeMillis() + ".mp4");
                v.put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4");
                v.put(MediaStore.MediaColumns.RELATIVE_PATH, "Movies/Gallery/");
                v.put(MediaStore.MediaColumns.IS_PENDING, 1);
                out = getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v);
                trim(out, start, end, silent);
                v.clear();
                v.put(MediaStore.MediaColumns.IS_PENDING, 0);
                getContentResolver().update(out, v, null, null);
                runOnUiThread(() -> { Ui.toast(this, "Saved in Movies/Gallery"); finish(); });
            } catch (Exception e) {
                if (out != null) getContentResolver().delete(out, null, null);
                runOnUiThread(() -> { saving = false; Ui.toast(this, "This video format cannot be trimmed"); });
            }
        }).start();
    }

    private void trim(Uri out, long start, long end, boolean silent) throws Exception {
        MediaExtractor ex = new MediaExtractor();
        MediaMetadataRetriever info = new MediaMetadataRetriever();
        MediaMuxer muxer = null;
        try (ParcelFileDescriptor fd = getContentResolver().openFileDescriptor(out, "rw")) {
            ex.setDataSource(this, uri, null);
            info.setDataSource(this, uri);
            muxer = new MediaMuxer(fd.getFileDescriptor(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            String rot = info.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
            if (rot != null) muxer.setOrientationHint(Integer.parseInt(rot));
            Map<Integer, Integer> tracks = new HashMap<>();
            int max = 4 * 1024 * 1024;
            for (int t = 0; t < ex.getTrackCount(); t++) {
                MediaFormat f = ex.getTrackFormat(t);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (!mime.startsWith("video/") && (silent || !mime.startsWith("audio/"))) continue;
                if (f.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) max = Math.max(max, f.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE));
                tracks.put(t, muxer.addTrack(f));
                ex.selectTrack(t);
            }
            muxer.start();
            ex.seekTo(start, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
            long base = Math.max(0, ex.getSampleTime());
            ByteBuffer buf = ByteBuffer.allocate(max);
            MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
            int live = tracks.size();
            while (live > 0) {
                int size = ex.readSampleData(buf, 0);
                if (size < 0) break;
                long t = ex.getSampleTime();
                int track = ex.getSampleTrackIndex();
                if (t > end) { ex.unselectTrack(track); live--; continue; }
                int flags = (ex.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) != 0 ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0;
                bi.set(0, size, Math.max(0, t - base), flags);
                muxer.writeSampleData(tracks.get(track), buf, bi);
                ex.advance();
            }
            muxer.stop();
        } finally {
            if (muxer != null) muxer.release();
            ex.release();
            info.release();
        }
    }
}
