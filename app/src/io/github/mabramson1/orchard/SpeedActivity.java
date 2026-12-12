// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.mabramson1.orchard;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.Display;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.window.OnBackInvokedDispatcher;

/**
 * Speed: what this phone is, how iOS is drawing right now (GPU or CPU, which driver, frames
 * a second, heat), and the settings that change it (SpeedProfile), with a restart of iOS to
 * apply them. The "right now" card refreshes every second.
 */
public final class SpeedActivity extends Activity {
    private Ui ui;
    private LinearLayout body;
    private TextView now;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (now != null) now.setText(nowText());
            main.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        WindowBrightness.apply(this);
        ui = new Ui(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(ui.bg);
        root.setFitsSystemWindows(true);
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(ui.dp(8), ui.dp(12), ui.dp(16), ui.dp(4));
        TextView back = new TextView(this);
        back.setText("‹");
        back.setTextSize(34);
        back.setTextColor(ui.ok);
        back.setPadding(ui.dp(8), 0, ui.dp(12), ui.dp(4));
        back.setContentDescription(getString(R.string.back));
        back.setOnClickListener(v -> finish());
        bar.addView(back);
        TextView title = new TextView(this);
        title.setText(R.string.speed_title);
        title.setTextSize(28);
        title.setTextColor(ui.textPrimary);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        bar.addView(title);
        root.addView(bar);
        ScrollView scroll = new ScrollView(this);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(ui.dp(16), ui.dp(4), ui.dp(16), ui.dp(24));
        scroll.addView(body);
        ui.column(body);
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        setContentView(root);
        if (Build.VERSION.SDK_INT >= 33)
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::finish);
        render();
    }

    @Override protected void onResume() {
        super.onResume();
        main.post(tick);
    }

    @Override protected void onPause() {
        main.removeCallbacks(tick);
        super.onPause();
    }

    private void render() {
        body.removeAllViews();

        LinearLayout g = ui.card(body, getString(R.string.speed_phone));
        ui.row(g, SpeedProfile.phoneName(), phoneText(), null);
        if (SpeedProfile.galaxyS24Ultra()) ui.footer(g, getString(R.string.speed_s24u_profile));

        g = ui.card(body, getString(R.string.speed_now));
        now = ui.row(g, getString(R.string.speed_now_label), nowText(), null);

        SharedPreferences display = getSharedPreferences(PhoneDisplay.PREFS, MODE_PRIVATE);
        int scale = display.getInt(PhoneDisplay.SCALE, 3);
        g = ui.card(body, getString(R.string.speed_settings));
        ui.row(g, getString(R.string.speed_quality),
                getString(scale == 2 ? R.string.speed_quality_2x : R.string.speed_quality_3x), v -> {
                    String[] labels = {getString(R.string.speed_quality_2x), getString(R.string.speed_quality_3x)};
                    ui.choose(getString(R.string.speed_quality), labels, scale == 2 ? 0 : 1, which -> {
                        display.edit().putInt(PhoneDisplay.SCALE, which == 0 ? 2 : 3).apply();
                        render();
                    });
                });
        int cap = SpeedProfile.fpsCap(this);
        ui.row(g, getString(R.string.speed_fps), capLabel(cap), v -> {
            String[] labels = new String[SpeedProfile.CAPS.length];
            int checked = 0;
            for (int i = 0; i < labels.length; i++) {
                labels[i] = capLabel(SpeedProfile.CAPS[i]);
                if (SpeedProfile.CAPS[i] == cap) checked = i;
            }
            ui.choose(getString(R.string.speed_fps), labels, checked, which -> {
                SpeedProfile.setFpsCap(this, SpeedProfile.CAPS[which]);
                render();
            });
        });
        if (Gpu.carriesTurnip(this)) {
            ui.switchRow(g, getString(R.string.speed_turnip), getString(R.string.speed_turnip_detail),
                    SpeedProfile.preferTurnip(this), (b, on) -> {
                        SpeedProfile.setPreferTurnip(this, on);
                        b.post(this::render);
                    });
        }
        ui.switchRow(g, getString(R.string.keep_item), getString(R.string.keep_detail),
                KeepIosService.enabled(this), (b, on) -> {
                    KeepIosService.setEnabled(this, on);
                    if (on) KeepIosService.start(this);
                });
        ui.switchRow(g, getString(R.string.speed_hud), getString(R.string.speed_hud_detail),
                SpeedProfile.hud(this), (b, on) -> SpeedProfile.setHud(this, on));
        ui.row(g, getString(R.string.speed_apply), getString(R.string.speed_apply_detail), v -> restartIos());
        ui.footer(g, getString(R.string.speed_settings_note));

        g = ui.card(body, getString(R.string.speed_tips));
        ui.footer(g, getString(SpeedProfile.galaxyS24Ultra() ? R.string.speed_tips_samsung : R.string.speed_tips_general));
        ui.row(g, getString(R.string.diag_title), null, v -> new BootDiagnostics().show(this));
        ui.row(g, getString(R.string.settings_logs), getString(R.string.speed_logs_detail),
                v -> startActivity(new Intent(this, SettingsActivity.class)));
    }

    private String capLabel(int hz) {
        return hz == 0 ? getString(R.string.speed_fps_auto, Math.round(Gpu.allowedRate(this, false)))
                : getString(R.string.speed_fps_hz, hz);
    }

    private String phoneText() {
        ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
        getSystemService(ActivityManager.class).getMemoryInfo(m);
        StringBuilder s = new StringBuilder(SpeedProfile.soc());
        s.append(" · ").append(Math.round(m.totalMem / 1e9)).append(" GB");
        Display d = getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        if (d != null) {
            Display.Mode mode = d.getMode();
            s.append("\n").append(mode.getPhysicalWidth()).append("×").append(mode.getPhysicalHeight())
                    .append(" @ ").append(Math.round(mode.getRefreshRate())).append(" Hz");
        }
        return s.toString();
    }

    private String nowText() {
        StringBuilder s = new StringBuilder();
        BootStats b = Kernel.stats;
        if (b == null || b.launched < 0) {
            s.append(getString(R.string.speed_not_running));
        } else synchronized (b) {
            String driver = Gpu.lastDriver(this);
            s.append(b.gpu ? getString(R.string.speed_gpu,
                    "turnip".equals(driver) ? "Turnip (Mesa)" : getString(R.string.speed_driver_system))
                    : getString(R.string.speed_cpu));
            if (b.fps >= 0) s.append("\n").append(getString(R.string.speed_fps_now, b.fps));
            if (b.ready >= 0) s.append("\n").append(getString(R.string.speed_boot, (b.ready - b.start) / 1000.0));
        }
        if (Build.VERSION.SDK_INT >= 29) {
            int status = getSystemService(PowerManager.class).getCurrentThermalStatus();
            String[] levels = getResources().getStringArray(R.array.diag_heat);
            if (status >= 0 && status < levels.length) s.append("\n").append(getString(R.string.speed_heat, levels[status]));
        }
        if (getSystemService(PowerManager.class).isPowerSaveMode()) s.append("\n").append(getString(R.string.speed_saver));
        return s.toString();
    }

    /** Restarts iOS with the settings as they are now, then shows it. */
    private void restartIos() {
        if (Device.current(this) != Device.PHONE || !Kernel.hasFirmware(this)) {
            Toast.makeText(this, R.string.speed_apply_later, Toast.LENGTH_LONG).show();
            return;
        }
        Context app = getApplicationContext();
        Toast.makeText(this, R.string.speed_restarting, Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            Kernel.restartPhone(app);
            main.post(() -> startActivity(new Intent(app, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP)));
        }, "speed restart").start();
    }
}
