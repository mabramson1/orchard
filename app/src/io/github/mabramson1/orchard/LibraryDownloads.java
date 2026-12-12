// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.mabramson1.orchard;

import android.app.Activity;
import android.app.DownloadManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * IPA downloads for the App Library, through Android's DownloadManager: they go on while the
 * library is closed, survive the network dropping, and show Android's own progress
 * notification. Each lands in the app's external files (library/), which only this app
 * reads; then it is handed to the IPA installer (Installer) as a file of the app's own.
 *
 * With the library open, a finished download is installed at once (AppLibraryActivity
 * polls). Otherwise Done (a receiver of DownloadManager's broadcast) posts a notification
 * that installs it when tapped: Android does not let a receiver open an activity itself.
 */
final class LibraryDownloads {
    /** MainActivity's extra: absolute paths of downloaded IPAs to install (only from dir()). */
    static final String EXTRA_PATHS = "io.github.mabramson1.orchard.library.PATHS";
    private static final String PREFS = "library-downloads", CHANNEL = "library";

    private LibraryDownloads() {}

    static File dir(Context c) {
        File d = new File(c.getExternalFilesDir(null), "library");
        d.mkdirs();
        return d;
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** A download under way or finished, as DownloadManager has it. */
    static final class State {
        final long id;
        final String bundleId, version, name;
        int status;            // DownloadManager.STATUS_*
        long done, total;
        String path;

        State(long id, String bundleId, String version, String name) {
            this.id = id;
            this.bundleId = bundleId;
            this.version = version;
            this.name = name;
        }
    }

    /** Starts downloading an app's IPA; its id, or -1 if DownloadManager refused it. */
    static long start(Context c, String url, String bundleId, String version, String name) {
        DownloadManager dm = c.getSystemService(DownloadManager.class);
        String file = safe(bundleId) + "-" + safe(version) + ".ipa";
        new File(dir(c), file).delete();
        DownloadManager.Request r = new DownloadManager.Request(Uri.parse(url))
                .setTitle(name)
                .setDescription(c.getString(R.string.library_downloading_for_ios))
                .setDestinationInExternalFilesDir(c, null, "library/" + file)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(false);
        r.addRequestHeader("User-Agent", "Orchard/" + UpdateCheck.currentVersion(c));
        long id;
        try {
            id = dm.enqueue(r);
        } catch (RuntimeException e) {
            return -1;
        }
        prefs(c).edit().putString(String.valueOf(id), bundleId + "\n" + version + "\n" + name).apply();
        return id;
    }

    /** Downloads this app started and not yet installed or dismissed. */
    static List<State> pending(Context c) {
        List<State> out = new ArrayList<>();
        for (String key : prefs(c).getAll().keySet()) {
            State s = state(c, Long.parseLong(key));
            if (s != null) out.add(s);
        }
        return out;
    }

    static State state(Context c, long id) {
        String rec = prefs(c).getString(String.valueOf(id), null);
        if (rec == null) return null;
        String[] p = rec.split("\n", 3);
        State s = new State(id, p[0], p.length > 1 ? p[1] : "", p.length > 2 ? p[2] : p[0]);
        DownloadManager dm = c.getSystemService(DownloadManager.class);
        try (Cursor cur = dm.query(new DownloadManager.Query().setFilterById(id))) {
            if (cur == null || !cur.moveToFirst()) {
                forget(c, id);
                return null;
            }
            s.status = cur.getInt(cur.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
            s.done = cur.getLong(cur.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR));
            s.total = cur.getLong(cur.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES));
            String local = cur.getString(cur.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_URI));
            if (local != null) s.path = Uri.parse(local).getPath();
        }
        return s;
    }

    static void cancel(Context c, long id) {
        c.getSystemService(DownloadManager.class).remove(id);
        forget(c, id);
    }

    private static void forget(Context c, long id) {
        prefs(c).edit().remove(String.valueOf(id)).apply();
    }

    /**
     * Hands a finished download to the IPA installer from an activity of this app, and
     * records the version as sent to iOS. False if the file is not one of the library's.
     */
    static boolean install(Activity a, State s) {
        File f = s.path == null ? null : ownFile(a, s.path);
        if (f == null) return false;
        forget(a, s.id);
        AppSources.markInstalled(a, s.bundleId, s.version);
        installFiles(a, java.util.Collections.singletonList(f));
        return true;
    }

    /** The IPA installer, given files of the library's own (an Intent built here, not sent). */
    static void installFiles(Activity a, List<File> files) {
        if (files.isEmpty()) return;
        ClipData clip = ClipData.newRawUri(null, Uri.fromFile(files.get(0)));
        for (int i = 1; i < files.size(); i++) clip.addItem(new ClipData.Item(Uri.fromFile(files.get(i))));
        Intent i = new Intent(Installer.ACTION);
        i.setClipData(clip);
        Installer.handle(a, i);
    }

    /**
     * MainActivity's side of a notification's tap: the paths in EXTRA_PATHS that are files of
     * the library's own (MainActivity is exported, so anything else is ignored).
     */
    static void handle(Activity a, Intent intent) {
        if (intent == null || !Installer.ACTION.equals(intent.getAction())) return;
        String[] paths = intent.getStringArrayExtra(EXTRA_PATHS);
        if (paths == null) return;
        List<File> files = new ArrayList<>();
        for (String p : paths) {
            File f = ownFile(a, p);
            if (f != null) files.add(f);
        }
        installFiles(a, files);
    }

    /** The file at `path` if it is an .ipa directly in dir(), else null. */
    private static File ownFile(Context c, String path) {
        try {
            File f = new File(path).getCanonicalFile();
            File d = dir(c).getCanonicalFile();
            if (!d.equals(f.getParentFile()) || !f.getName().toLowerCase(Locale.ROOT).endsWith(".ipa") || !f.isFile())
                return null;
            return f;
        } catch (IOException e) {
            return null;
        }
    }

    private static String safe(String s) {
        return s.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    /** DownloadManager's word that one of ours finished, while the library is not open. */
    public static final class Done extends BroadcastReceiver {
        @Override
        public void onReceive(Context c, Intent intent) {
            long id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1);
            if (AppLibraryActivity.visible) return;  // the library installs it itself
            State s = state(c, id);
            if (s == null || s.status != DownloadManager.STATUS_SUCCESSFUL || s.path == null) return;
            NotificationManager nm = c.getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, c.getString(R.string.library_title),
                    NotificationManager.IMPORTANCE_DEFAULT));
            prefs(c).edit().remove(String.valueOf(id)).apply();
            AppSources.markInstalled(c, s.bundleId, s.version);
            Intent open = new Intent(c, MainActivity.class)
                    .setAction(Installer.ACTION)
                    .putExtra(EXTRA_PATHS, new String[] {s.path})
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            PendingIntent pi = PendingIntent.getActivity(c, (int) id, open,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            Notification n = new Notification.Builder(c, CHANNEL)
                    .setSmallIcon(android.R.drawable.stat_sys_download_done)
                    .setContentTitle(c.getString(R.string.library_ready_title, s.name))
                    .setContentText(c.getString(R.string.library_ready_body))
                    .setContentIntent(pi)
                    .setAutoCancel(true)
                    .build();
            try {
                nm.notify((int) id, n);
            } catch (SecurityException e) {
                // Notifications not allowed: the IPA stays in the library's folder.
            }
        }
    }
}
