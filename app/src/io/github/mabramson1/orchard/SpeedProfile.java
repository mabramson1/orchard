// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.mabramson1.orchard;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

/**
 * Orchard's speed settings, and the defaults it picks for a phone it knows.
 *
 * Much of iOS's drawing here is done on the CPU even with the GPU on: RenderBox (SwiftUI)
 * and Core Graphics (text, images) rasterize in software (Gpu.options sets RB_DISABLE_GPU),
 * and that work grows with the pixels drawn. Drawing at 2× instead of 3× is 4/9 of the
 * pixels, the largest single saving. Frame rate is the other: a guest beating at 120 Hz does
 * twice the work of one at 60, and one that cannot keep 120 stutters where 60 is even.
 *
 * Galaxy S24 Ultra (SM-S928*, Snapdragon 8 Gen 3 for Galaxy, Adreno 750, 12 GB): its
 * defaults, set once on its first start (and never over a choice the user made), are 2×
 * drawing and the screen's own rate. Turnip is offered as an experiment there; the
 * device's driver stays the default, Turnip only when the user asks for it, with the
 * device's driver still tried if Turnip's host does not start.
 */
final class SpeedProfile {
    static final String PREFS = "speed";
    static final String FPS_CAP = "fps_cap", PREFER_TURNIP = "driver_first", APPLIED = "applied_profile", HUD = "hud";
    static final int[] CAPS = {0, 60, 90, 120};  // 0: the screen's own rate

    private SpeedProfile() {}

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Samsung's model numbers: SM-S928* is the S24 Ultra (every region: all are Snapdragon). */
    static boolean galaxyS24Ultra() {
        return "samsung".equalsIgnoreCase(Build.MANUFACTURER) && Build.MODEL != null
                && Build.MODEL.toUpperCase(java.util.Locale.ROOT).startsWith("SM-S928");
    }

    /** The phone's name for the speed page: its marketing name where Orchard knows it. */
    static String phoneName() {
        if (galaxyS24Ultra()) return "Galaxy S24 Ultra (" + Build.MODEL + ")";
        return Build.MANUFACTURER + " " + Build.MODEL;
    }

    static String soc() {
        if (Build.VERSION.SDK_INT >= 31) return Build.SOC_MANUFACTURER + " " + Build.SOC_MODEL;
        return Build.HARDWARE;
    }

    /** On a known phone's first start: its defaults, where the user has not chosen. */
    static void applyOnce(Context c) {
        SharedPreferences p = prefs(c);
        if (!galaxyS24Ultra() || p.getBoolean(APPLIED, false)) return;
        SharedPreferences display = c.getSharedPreferences(PhoneDisplay.PREFS, Context.MODE_PRIVATE);
        if (!display.contains(PhoneDisplay.SCALE)) display.edit().putInt(PhoneDisplay.SCALE, 2).apply();
        p.edit().putBoolean(APPLIED, true).apply();
    }

    /** The cap on iOS's frame rate, in Hz; 0 for the screen's own. */
    static int fpsCap(Context c) {
        return prefs(c).getInt(FPS_CAP, 0);
    }

    static void setFpsCap(Context c, int hz) {
        prefs(c).edit().putInt(FPS_CAP, hz).apply();
    }

    /** The GPU driver to try first: "auto" (upstream's choice), "turnip" or "system". */
    static String driver(Context c) {
        return prefs(c).getString(PREFER_TURNIP, "auto");
    }

    static boolean preferTurnip(Context c) {
        return "turnip".equals(driver(c));
    }

    /** On: Turnip first. Off: the phone's driver first, even if Turnip was the last to work. */
    static void setPreferTurnip(Context c, boolean on) {
        prefs(c).edit().putString(PREFER_TURNIP, on ? "turnip" : "system").apply();
    }

    /** Is Speed's readout shown over iOS (SpeedHud)? */
    static boolean hud(Context c) {
        return prefs(c).getBoolean(HUD, false);
    }

    static void setHud(Context c, boolean on) {
        prefs(c).edit().putBoolean(HUD, on).apply();
    }

    /** The rate the guest is booted at: the screen's allowed rate under the user's cap. */
    static float capped(Context c, float allowed) {
        int cap = fpsCap(c);
        return cap > 0 && allowed > cap ? cap : allowed;
    }
}
