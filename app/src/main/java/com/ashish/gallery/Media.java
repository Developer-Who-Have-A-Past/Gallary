package com.ashish.gallery;

import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import java.util.*;

final class Media {
    long id, taken, size, duration, expires;
    String name, mime, path, album;
    int width, height;
    boolean video, favourite;

    Uri uri() {
        return ContentUris.withAppendedId(video ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                : MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id);
    }

    static List<Media> load(Context c, boolean trashed) {
        String[] cols = {"_id", "media_type", "_display_name", "mime_type", "relative_path", "bucket_display_name",
                "datetaken", "date_modified", "_size", "duration", "width", "height", "is_favorite", "date_expires"};
        Bundle q = new Bundle();
        q.putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, "media_type IN (1,3)");
        q.putString(android.content.ContentResolver.QUERY_ARG_SQL_SORT_ORDER, "COALESCE(datetaken, date_modified*1000) DESC");
        if (trashed) q.putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_ONLY);
        List<Media> out = new ArrayList<>();
        try (Cursor k = c.getContentResolver().query(MediaStore.Files.getContentUri("external"), cols, q, null)) {
            while (k != null && k.moveToNext()) {
                Media m = new Media();
                m.id = k.getLong(0);
                m.video = k.getInt(1) == 3;
                m.name = str(k.getString(2), "file");
                m.mime = str(k.getString(3), m.video ? "video/mp4" : "image/jpeg");
                m.path = str(k.getString(4), "");
                m.album = str(k.getString(5), "Internal storage");
                m.taken = k.getLong(6) > 0 ? k.getLong(6) : k.getLong(7) * 1000;
                m.size = k.getLong(8);
                m.duration = k.getLong(9);
                m.width = k.getInt(10);
                m.height = k.getInt(11);
                m.favourite = k.getInt(12) == 1;
                m.expires = k.getLong(13) * 1000;
                out.add(m);
            }
        } catch (SecurityException ignored) { }
        return out;
    }

    private static String str(String s, String d) { return s == null ? d : s; }
}
