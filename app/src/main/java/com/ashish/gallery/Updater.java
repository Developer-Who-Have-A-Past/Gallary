package com.ashish.gallery;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Scanner;

/** Offers a newer APK from GitHub Releases (tags look like build-12). */
final class Updater {
    static void check(Activity a) {
        String repo = a.getString(R.string.update_repo);
        if (repo.isEmpty()) return; // local build
        new Thread(() -> {
            try {
                long mine = a.getPackageManager().getPackageInfo(a.getPackageName(), 0).getLongVersionCode();
                HttpURLConnection c = (HttpURLConnection)
                        new URL("https://api.github.com/repos/" + repo + "/releases/latest").openConnection();
                c.setConnectTimeout(8000);
                c.setReadTimeout(8000);
                c.setRequestProperty("User-Agent", "Gallery");
                String body;
                try (InputStream in = c.getInputStream();
                     Scanner s = new Scanner(in, StandardCharsets.UTF_8.name())) {
                    body = s.useDelimiter("\\A").next();
                } finally {
                    c.disconnect();
                }
                JSONObject release = new JSONObject(body);
                String tag = release.getString("tag_name");
                long newest = Long.parseLong(tag.substring(tag.lastIndexOf('-') + 1));
                if (newest <= mine) return;
                JSONArray assets = release.getJSONArray("assets");
                for (int i = 0; i < assets.length(); i++) {
                    JSONObject f = assets.getJSONObject(i);
                    if (!f.getString("name").endsWith(".apk")) continue;
                    Uri url = Uri.parse(f.getString("browser_download_url"));
                    a.runOnUiThread(() -> show(a, newest, url));
                    return;
                }
            } catch (Exception ignored) {
                // Offline or GitHub unreachable: keep using the app.
            }
        }).start();
    }

    private static void show(Activity a, long build, Uri url) {
        if (a.isFinishing() || a.isDestroyed()) return;
        new AlertDialog.Builder(a)
                .setTitle("Update available")
                .setMessage("Build " + build + " is ready to download.")
                .setNegativeButton("Later", null)
                .setPositiveButton("Download", (d, w) -> {
                    try {
                        a.startActivity(new Intent(Intent.ACTION_VIEW, url));
                    } catch (Exception ignored) {
                        // No browser installed.
                    }
                })
                .show();
    }
}
