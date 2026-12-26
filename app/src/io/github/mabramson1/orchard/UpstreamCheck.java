// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.mabramson1.orchard;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Has iDroid, the project Orchard is a fork of, released a newer version than the one
 * Orchard is built on? Orchard's iOS engine is upstream's (scripts/build-orchard-apk.sh), so a
 * new upstream release means a rebased Orchard would carry its fixes. Asked at most twice a
 * day; the last answer is kept for the About page.
 */
final class UpstreamCheck {
    /** The upstream release this build's app/ and native parts come from (orchard/UPSTREAM_TAG). */
    static final String BASE = "0.12.0";  // plus the beta commits in orchard/UPSTREAM (ORCHARD.md)
    static final String REPO = "tiann/iDroid";
    private static final String PREFS = "upstream", LATEST = "latest", AT = "at";
    private static final long EVERY = 12 * 3600 * 1000L;

    interface Result {
        /** On the main thread: upstream's latest version if newer than BASE, else null. */
        void done(String newer);
    }

    private UpstreamCheck() {}

    /** The last answer without asking: upstream's newer version, or null. */
    static String known(Context c) {
        String v = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(LATEST, null);
        return v != null && AppSources.newer(v, BASE) ? v : null;
    }

    static void check(Context c, Result r) {
        Context app = c.getApplicationContext();
        SharedPreferences p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        Handler main = new Handler(Looper.getMainLooper());
        if (System.currentTimeMillis() - p.getLong(AT, 0) < EVERY) {
            String v = known(app);
            main.post(() -> r.done(v));
            return;
        }
        new Thread(() -> {
            String latest = null;
            try {
                HttpURLConnection h = (HttpURLConnection) new URL(
                        "https://api.github.com/repos/" + REPO + "/releases/latest").openConnection();
                h.setConnectTimeout(8000);
                h.setReadTimeout(15000);
                h.setRequestProperty("Accept", "application/vnd.github+json");
                h.setRequestProperty("User-Agent", "Orchard/" + UpdateCheck.currentVersion(app));
                try (InputStream in = h.getInputStream()) {
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    for (int n; (n = in.read(buf)) > 0 && out.size() < (1 << 20); ) out.write(buf, 0, n);
                    String tag = new JSONObject(out.toString("UTF-8")).optString("tag_name", "");
                    if (tag.startsWith("v")) tag = tag.substring(1);
                    if (!tag.isEmpty()) latest = tag;
                } finally {
                    h.disconnect();
                }
            } catch (Exception e) {
                latest = null;
            }
            if (latest != null) p.edit().putString(LATEST, latest).putLong(AT, System.currentTimeMillis()).apply();
            String v = known(app);
            main.post(() -> r.done(v));
        }, "upstream-check").start();
    }
}
