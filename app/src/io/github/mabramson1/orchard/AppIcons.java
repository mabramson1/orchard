// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.mabramson1.orchard;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * App icons for the App Library: fetched once from a source's iconURL, scaled down to the
 * size they are shown at, kept on disk (cache/library-icons/) and in memory. A view gets its
 * icon only if it still asks for the same URL when the icon arrives (the list is redrawn
 * often).
 */
final class AppIcons {
    private static final int MAX_BYTES = 2 << 20;
    private static final LruCache<String, Bitmap> memory = new LruCache<String, Bitmap>(8 << 20) {
        @Override protected int sizeOf(String k, Bitmap b) {
            return b.getByteCount();
        }
    };
    private static final ExecutorService workers = Executors.newFixedThreadPool(3);
    private static final Handler main = new Handler(Looper.getMainLooper());

    private AppIcons() {}

    /** Shows the icon at `url` in `view` when it is there, `px` pixels square. */
    static void load(Context c, String url, ImageView view, int px) {
        view.setTag(url);
        if (url == null || url.isEmpty()) return;
        Bitmap hit = memory.get(url);
        if (hit != null) {
            view.setImageBitmap(hit);
            return;
        }
        Context app = c.getApplicationContext();
        workers.execute(() -> {
            Bitmap b = fetch(app, url, px);
            if (b == null) return;
            memory.put(url, b);
            main.post(() -> {
                if (url.equals(view.getTag())) view.setImageBitmap(b);
            });
        });
    }

    private static Bitmap fetch(Context c, String url, int px) {
        File dir = new File(c.getCacheDir(), "library-icons");
        File f = new File(dir, Integer.toHexString(url.hashCode()) + "-" + px + ".png");
        if (f.isFile()) {
            Bitmap b = BitmapFactory.decodeFile(f.getPath());
            if (b != null) return b;
        }
        try {
            HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
            h.setConnectTimeout(8000);
            h.setReadTimeout(15000);
            h.setInstanceFollowRedirects(true);
            byte[] data;
            try (InputStream in = h.getInputStream()) {
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                for (int n; (n = in.read(buf)) > 0; ) {
                    out.write(buf, 0, n);
                    if (out.size() > MAX_BYTES) return null;
                }
                data = out.toByteArray();
            } finally {
                h.disconnect();
            }
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, o);
            int sample = 1;
            while (o.outWidth / (sample * 2) >= px && o.outHeight / (sample * 2) >= px) sample *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            Bitmap raw = BitmapFactory.decodeByteArray(data, 0, data.length, o);
            if (raw == null) return null;
            Bitmap b = Bitmap.createScaledBitmap(raw, px, px, true);
            dir.mkdirs();
            try (FileOutputStream out = new FileOutputStream(f)) {
                b.compress(Bitmap.CompressFormat.PNG, 100, out);
            }
            return b;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }
}
