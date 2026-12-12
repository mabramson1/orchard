// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.mabramson1.orchard;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The App Library's catalogues: AltStore-format sources (JSON: a name and a list of apps,
 * each with versions and a download URL for its IPA). Developers publish these for apps
 * they distribute themselves, outside Apple's App Store. Only IPAs that are not FairPlay
 * encrypted run in iOS here; App Store copies do not (README.md, "Install .ipa apps").
 *
 * Sources are kept in preferences; each one's last answer is cached in files/library/ so
 * the library opens with something before the network answers.
 */
final class AppSources {
    static final String PREFS = "library";
    private static final String SOURCES = "sources", INSTALLED = "installed.";
    /** Catalogues their developers publish (checked December 2026): UTM, Provenance. */
    static final String[] DEFAULTS = {
            "https://alt.getutm.app",
            "https://provenance-emu.com/apps.json",
    };
    private static final int MAX_BYTES = 8 << 20;

    /** One version of an app: where its IPA is. */
    static final class Version {
        final String version, date, url, notes, minOs, sha256;
        final long size;

        Version(String version, String date, String url, long size, String notes, String minOs, String sha256) {
            this.version = version;
            this.date = date;
            this.url = url;
            this.size = size;
            this.notes = notes;
            this.minOs = minOs;
            this.sha256 = sha256 != null && sha256.matches("(?i)[0-9a-f]{64}") ? sha256.toLowerCase(Locale.ROOT) : "";
        }
    }

    /** An app of a source, newest version first. */
    static final class App {
        final String name, bundleId, developer, subtitle, description, iconUrl, source;
        final List<Version> versions;

        App(String name, String bundleId, String developer, String subtitle, String description, String iconUrl,
            String source, List<Version> versions) {
            this.name = name;
            this.bundleId = bundleId;
            this.developer = developer;
            this.subtitle = subtitle;
            this.description = description;
            this.iconUrl = iconUrl;
            this.source = source;
            this.versions = versions;
        }

        Version latest() {
            return versions.isEmpty() ? null : versions.get(0);
        }

        boolean matches(String query) {
            if (query == null || query.isEmpty()) return true;
            String q = query.toLowerCase(Locale.ROOT);
            return name.toLowerCase(Locale.ROOT).contains(q) || developer.toLowerCase(Locale.ROOT).contains(q)
                    || subtitle.toLowerCase(Locale.ROOT).contains(q) || bundleId.toLowerCase(Locale.ROOT).contains(q);
        }
    }

    /** A source as last read: its name and apps, or the reason it could not be read. */
    static final class Source {
        final String url;
        String name;
        List<App> apps = new ArrayList<>();
        String error;

        Source(String url) {
            this.url = url;
            this.name = host(url);
        }
    }

    private AppSources() {}

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** The sources' URLs, in the order they were added; the defaults the first time. */
    static List<String> urls(Context c) {
        String saved = prefs(c).getString(SOURCES, null);
        List<String> out = new ArrayList<>();
        if (saved == null) {
            Collections.addAll(out, DEFAULTS);
            return out;
        }
        for (String s : saved.split("\n")) if (!s.trim().isEmpty()) out.add(s.trim());
        return out;
    }

    private static void save(Context c, List<String> urls) {
        prefs(c).edit().putString(SOURCES, android.text.TextUtils.join("\n", urls)).apply();
    }

    /** Adds a source; false if it is not an http(s) URL or is there already. */
    static boolean add(Context c, String url) {
        url = url.trim();
        if (!url.startsWith("https://") && !url.startsWith("http://")) url = "https://" + url;
        try {
            new URL(url);
        } catch (IOException e) {
            return false;
        }
        Set<String> all = new LinkedHashSet<>(urls(c));
        if (!all.add(url)) return false;
        save(c, new ArrayList<>(all));
        return true;
    }

    static void remove(Context c, String url) {
        List<String> all = urls(c);
        all.remove(url);
        save(c, all);
        cacheFile(c, url).delete();
    }

    // ---- what was sent to iOS from here ----

    /**
     * The version of an app last handed to iOS's installer from the library, or null. The
     * library prefers what the installer reported (LibraryStatus); this is what was sent.
     */
    static String sentVersion(Context c, String bundleId) {
        return prefs(c).getString(INSTALLED + bundleId, null);
    }

    static void markInstalled(Context c, String bundleId, String version) {
        prefs(c).edit().putString(INSTALLED + bundleId, version).apply();
    }

    /** Is `a` a newer version than `b`? Numbers compare as numbers ("1.10" > "1.9"). */
    static boolean newer(String a, String b) {
        if (a == null || b == null) return false;
        String[] x = a.split("[.\\-+ ]"), y = b.split("[.\\-+ ]");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            String p = i < x.length ? x[i] : "0", q = i < y.length ? y[i] : "0";
            int cmp;
            if (p.matches("\\d+") && q.matches("\\d+")) {
                cmp = Long.compare(Long.parseLong(p.length() > 18 ? p.substring(0, 18) : p),
                        Long.parseLong(q.length() > 18 ? q.substring(0, 18) : q));
            } else {
                cmp = p.compareTo(q);
            }
            if (cmp != 0) return cmp > 0;
        }
        return false;
    }

    // ---- reading sources ----

    /** The source from its cache (files/library/), or an empty one. */
    static Source cached(Context c, String url) {
        Source s = new Source(url);
        File f = cacheFile(c, url);
        if (!f.isFile()) return s;
        try (InputStream in = new java.io.FileInputStream(f)) {
            parse(s, readAll(in));
        } catch (IOException | JSONException e) {
            s.error = null;  // a bad cache is as good as none
        }
        return s;
    }

    /** The source from the network (on a worker thread); its cache is updated on success. */
    static Source fetch(Context c, String url) {
        Source s = new Source(url);
        try {
            HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
            h.setConnectTimeout(10_000);
            h.setReadTimeout(20_000);
            h.setInstanceFollowRedirects(true);
            h.setRequestProperty("Accept", "application/json");
            h.setRequestProperty("User-Agent", "Orchard/" + UpdateCheck.currentVersion(c));
            try {
                int code = h.getResponseCode();
                if (code != 200) throw new IOException("HTTP " + code);
                String body = readAll(h.getInputStream());
                parse(s, body);
                File f = cacheFile(c, url);
                f.getParentFile().mkdirs();
                try (FileOutputStream out = new FileOutputStream(f)) {
                    out.write(body.getBytes(StandardCharsets.UTF_8));
                }
            } finally {
                h.disconnect();
            }
        } catch (IOException | JSONException e) {
            Source old = cached(c, url);
            old.error = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            return old;
        }
        return s;
    }

    /** Reads AltStore's format: apps[] with versions[] (current), or version/downloadURL on the app (older). */
    static void parse(Source s, String json) throws JSONException {
        JSONObject root = new JSONObject(json);
        s.name = root.optString("name", s.name);
        JSONArray apps = root.optJSONArray("apps");
        s.apps = new ArrayList<>();
        for (int i = 0; apps != null && i < apps.length(); i++) {
            JSONObject a = apps.optJSONObject(i);
            if (a == null) continue;
            List<Version> versions = new ArrayList<>();
            JSONArray vs = a.optJSONArray("versions");
            for (int j = 0; vs != null && j < vs.length(); j++) {
                JSONObject v = vs.optJSONObject(j);
                if (v == null || v.optString("downloadURL").isEmpty()) continue;
                versions.add(new Version(v.optString("version", "?"), v.optString("date", ""),
                        v.optString("downloadURL"), v.optLong("size", -1),
                        v.optString("localizedDescription", ""), v.optString("minOSVersion", ""),
                        v.optString("sha256", "")));
            }
            if (versions.isEmpty() && !a.optString("downloadURL").isEmpty()) {
                versions.add(new Version(a.optString("version", "?"), a.optString("versionDate", ""),
                        a.optString("downloadURL"), a.optLong("size", -1),
                        a.optString("versionDescription", ""), a.optString("minOSVersion", ""),
                        a.optString("sha256", "")));
            }
            if (versions.isEmpty()) continue;
            String bundle = a.optString("bundleIdentifier", a.optString("name"));
            s.apps.add(new App(a.optString("name", bundle), bundle, a.optString("developerName", ""),
                    a.optString("subtitle", ""), a.optString("localizedDescription", ""),
                    a.optString("iconURL", ""), s.name, versions));
        }
    }

    private static File cacheFile(Context c, String url) {
        return new File(new File(c.getFilesDir(), "library"),
                "source-" + Integer.toHexString(url.hashCode()) + ".json");
    }

    static String host(String url) {
        try {
            return new URL(url).getHost();
        } catch (IOException e) {
            return url;
        }
    }

    private static String readAll(InputStream in) throws IOException {
        try (InputStream i = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            for (int n; (n = i.read(buf)) > 0; ) {
                out.write(buf, 0, n);
                if (out.size() > MAX_BYTES) throw new IOException("source larger than 8 MB");
            }
            return out.toString("UTF-8");
        }
    }
}
