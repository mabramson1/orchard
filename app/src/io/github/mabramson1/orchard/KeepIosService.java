// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.mabramson1.orchard;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.IBinder;

/**
 * Keeps iOS running while Orchard is in the background (Speed → "Keep iOS running").
 *
 * iOS is this app's processes. Once its screen is gone, Android caches the app: the cached
 * apps freezer stops every process in it, iOS's included, and memory pressure or a Samsung
 * sleeping-apps rule kills them, after which coming back is a cold boot. A foreground service,
 * with its notification, keeps the app a foreground-service process: not frozen and the last
 * to be killed, so iOS goes on (music, downloads) and coming back is instant. Its sound link
 * is left open while away (MainActivity.keptSound), so what iOS plays is heard.
 *
 * It runs while iOS does: started with a boot when on, stopped by its notification's "Shut
 * down iOS", which powers iOS off too, or when the setting is turned off.
 */
public final class KeepIosService extends Service {
    private static final String CHANNEL = "keep-ios", ON = "keep_ios", STOP = "io.github.mabramson1.orchard.STOP_IOS";
    private static final int ID = 0x0c4a2e;

    static boolean enabled(Context c) {
        return prefs(c).getBoolean(ON, false);
    }

    static void setEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(ON, on).apply();
        if (!on) c.stopService(new Intent(c, KeepIosService.class));
    }

    private static SharedPreferences prefs(Context c) {
        return SpeedProfile.prefs(c);
    }

    /** From the app's visible screen, as iOS starts or is shown: start keeping it, if on. */
    static void start(Context c) {
        if (!enabled(c) || Device.current(c) != Device.PHONE || !Kernel.hasFirmware(c)) return;
        try {
            c.startForegroundService(new Intent(c, KeepIosService.class));
        } catch (RuntimeException e) {
            // Android refused (a start from the background): iOS runs as before, unprotected.
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && STOP.equals(intent.getAction())) {
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
            MainActivity.stopKeptSound();
            new Thread(Kernel::shutdown, "ios-shutdown").start();
            return START_NOT_STICKY;
        }
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, getString(R.string.keep_channel),
                NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, KeepIosService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(getString(R.string.keep_title))
                .setContentText(getString(R.string.keep_body))
                .setContentIntent(open)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(null, getString(R.string.keep_stop), stop).build())
                .build();
        try {
            startForeground(ID, n);
        } catch (RuntimeException e) {
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
