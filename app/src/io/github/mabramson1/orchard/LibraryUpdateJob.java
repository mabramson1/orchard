// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.mabramson1.orchard;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;

import java.util.ArrayList;
import java.util.List;

/**
 * The App Library's daily look for updates, while Orchard is closed: Android runs it about
 * once a day on a network, not on a low battery. It reads every source and, if apps on iOS
 * from the library have newer versions, posts one notification that opens the library.
 * The same apps are not announced twice for the same versions.
 */
public final class LibraryUpdateJob extends JobService {
    private static final int JOB = 0x0c4a2d;
    private static final String CHANNEL = "library-updates", ENABLED = "daily_updates", SEEN = "announced";
    private volatile Thread worker;

    static boolean enabled(Context c) {
        return c.getSharedPreferences(AppSources.PREFS, MODE_PRIVATE).getBoolean(ENABLED, true);
    }

    static void setEnabled(Context c, boolean on) {
        c.getSharedPreferences(AppSources.PREFS, MODE_PRIVATE).edit().putBoolean(ENABLED, on).apply();
        schedule(c);
    }

    /** Schedules the daily check, or cancels it if it is off. Cheap to call often. */
    static void schedule(Context c) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (js == null) return;
        if (!enabled(c)) {
            js.cancel(JOB);
            return;
        }
        if (js.getPendingJob(JOB) != null) return;
        JobInfo job = new JobInfo.Builder(JOB, new ComponentName(c, LibraryUpdateJob.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setRequiresBatteryNotLow(true)
                .setPeriodic(24L * 60 * 60 * 1000, 6L * 60 * 60 * 1000)
                .setPersisted(false)
                .build();
        try {
            js.schedule(job);
        } catch (RuntimeException ignored) {
            // Too many jobs or a restricted app: the library still checks when it opens.
        }
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        Context c = getApplicationContext();
        worker = new Thread(() -> {
            try {
                check(c);
            } finally {
                jobFinished(params, false);
            }
        }, "library-updates");
        worker.start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        Thread t = worker;
        if (t != null) t.interrupt();
        return true;
    }

    private static void check(Context c) {
        List<AppSources.App> apps = new ArrayList<>();
        for (String url : AppSources.urls(c)) {
            if (Thread.currentThread().isInterrupted()) return;
            apps.addAll(AppSources.fetch(c, url).apps);
        }
        LibraryStatus status = LibraryStatus.read(c, apps);
        List<String> names = new ArrayList<>();
        StringBuilder key = new StringBuilder();
        for (AppSources.App a : apps) {
            String have = status.installed(c, a.bundleId);
            if (have == null || a.latest() == null) continue;
            String latest = LibraryStatus.clean(a.latest().version);
            if (AppSources.newer(latest, LibraryStatus.clean(have))) {
                names.add(a.name);
                key.append(a.bundleId).append('=').append(latest).append(';');
            }
        }
        android.content.SharedPreferences p = c.getSharedPreferences(AppSources.PREFS, MODE_PRIVATE);
        if (names.isEmpty() || key.toString().equals(p.getString(SEEN, ""))) return;
        p.edit().putString(SEEN, key.toString()).apply();
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, c.getString(R.string.library_updates_channel),
                NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(c, JOB,
                new Intent(c, AppLibraryActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n = new Notification.Builder(c, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(c.getResources().getQuantityString(R.plurals.library_updates_ready, names.size(), names.size()))
                .setContentText(android.text.TextUtils.join(", ", names))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build();
        try {
            nm.notify(JOB, n);
        } catch (SecurityException ignored) { }
    }
}
