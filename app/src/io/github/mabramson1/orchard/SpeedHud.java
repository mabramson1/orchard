// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.mabramson1.orchard;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.PowerManager;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

/**
 * Speed's readout over iOS (Speed → "Show readout over iOS"): frames a second, GPU or CPU,
 * and heat, in a small pill at the top of the screen, once a second. It takes no touches:
 * every touch goes to the panel under it. Frames counted the way the boot diagnostics count
 * them (BootStats.fps, sampled by PanelView).
 */
final class SpeedHud {
    private SpeedHud() {}

    /** The panel with the readout over it, or the panel alone when the readout is off. */
    static View wrap(Context c, PanelView panel) {
        if (!SpeedProfile.hud(c)) return panel;
        FrameLayout all = new FrameLayout(c);
        all.setMotionEventSplittingEnabled(false);
        all.addView(panel);
        TextView t = new TextView(c);
        float d = c.getResources().getDisplayMetrics().density;
        t.setTextSize(11);
        t.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        t.setTextColor(0xFFFFFFFF);
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(0x99000000);
        pill.setCornerRadius(10 * d);
        t.setBackground(pill);
        t.setPadding(Math.round(8 * d), Math.round(3 * d), Math.round(8 * d), Math.round(3 * d));
        t.setClickable(false);
        t.setFocusable(false);
        t.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        lp.topMargin = Math.round(44 * d);  // below the camera hole and iOS's status bar
        all.addView(t, lp);
        Runnable tick = new Runnable() {
            @Override public void run() {
                t.setText(text(c));
                t.postDelayed(this, 1000);
            }
        };
        t.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {
                t.post(tick);
            }

            @Override public void onViewDetachedFromWindow(View v) {
                t.removeCallbacks(tick);
            }
        });
        return all;
    }

    private static String text(Context c) {
        StringBuilder s = new StringBuilder();
        BootStats b = Kernel.stats;
        if (b == null || b.launched < 0) return "iOS —";
        synchronized (b) {
            s.append(b.fps >= 0 ? b.fps + " fps" : "— fps");
            s.append(b.gpu ? " · GPU" : " · CPU!");
        }
        if (Build.VERSION.SDK_INT >= 29) {
            int heat = c.getSystemService(PowerManager.class).getCurrentThermalStatus();
            if (heat >= PowerManager.THERMAL_STATUS_MODERATE) s.append(" · hot ").append(heat);
        }
        if (c.getSystemService(PowerManager.class).isPowerSaveMode()) s.append(" · saver");
        return s.toString();
    }
}
