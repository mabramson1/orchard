// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.mabramson1.orchard;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.window.OnBackInvokedDispatcher;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The App Library: apps for iOS from the sources the user keeps (AppSources), searched in
 * one list, installed with a tap (download: LibraryDownloads; install: Installer), with the
 * apps that have a newer version than the one sent from here listed first. Also: an IPA
 * from a URL, and the sources themselves (add, remove).
 */
public final class AppLibraryActivity extends Activity {
    /** Is the library on screen (it installs finished downloads itself then)? */
    static volatile boolean visible;

    private Ui ui;
    private LinearLayout body;
    private EditText search;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, AppSources.Source> sources = new HashMap<>();
    private final Map<Long, TextView> progressRows = new HashMap<>();
    private final java.util.Set<Long> verifying = new java.util.HashSet<>();
    private LibraryStatus status;
    private boolean refreshing;
    private String query = "";

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            pollDownloads();
            main.postDelayed(this, 700);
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
        title.setText(R.string.library_title);
        title.setTextSize(28);
        title.setTextColor(ui.textPrimary);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        bar.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        TextView reload = new TextView(this);
        reload.setText("↻");
        reload.setTextSize(26);
        reload.setTextColor(ui.accent);
        reload.setPadding(ui.dp(12), 0, ui.dp(4), 0);
        reload.setContentDescription(getString(R.string.library_refresh));
        reload.setOnClickListener(v -> refresh());
        bar.addView(reload);
        root.addView(bar);

        search = new EditText(this);
        search.setHint(R.string.library_search);
        search.setSingleLine();
        search.setTextColor(ui.textPrimary);
        search.setHintTextColor(ui.textSecondary);
        search.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_FILTER);
        search.setBackground(ui.sheet(ui.dp(10)));
        search.setPadding(ui.dp(14), ui.dp(10), ui.dp(14), ui.dp(10));
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                query = s.toString().trim();
                render();
            }
        });
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        sp.leftMargin = sp.rightMargin = ui.dp(16);
        root.addView(search, sp);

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

        for (String url : AppSources.urls(this)) sources.put(url, AppSources.cached(this, url));
        render();
        refresh();
        LibraryUpdateJob.schedule(this);
    }

    @Override protected void onResume() {
        super.onResume();
        visible = true;
        main.post(poll);
    }

    @Override protected void onPause() {
        visible = false;
        main.removeCallbacks(poll);
        super.onPause();
    }

    // ---- data ----

    private void refresh() {
        if (refreshing) return;
        refreshing = true;
        render();
        final List<String> urls = AppSources.urls(this);
        new Thread(() -> {
            Map<String, AppSources.Source> got = new HashMap<>();
            for (String url : urls) got.put(url, AppSources.fetch(getApplicationContext(), url));
            main.post(() -> {
                sources.clear();
                sources.putAll(got);
                refreshing = false;
                render();
            });
        }, "library-refresh").start();
    }

    private List<AppSources.App> allApps() {
        List<AppSources.App> out = new ArrayList<>();
        for (String url : AppSources.urls(this)) {
            AppSources.Source s = sources.get(url);
            if (s != null) out.addAll(s.apps);
        }
        Collections.sort(out, (a, b) -> a.name.compareToIgnoreCase(b.name));
        return out;
    }

    /** The version on iOS as far as the library knows, file-safe (LibraryStatus), or null. */
    private String installed(AppSources.App a) {
        String v = status == null ? AppSources.sentVersion(this, a.bundleId) : status.installed(this, a.bundleId);
        return v == null ? null : LibraryStatus.clean(v);
    }

    private boolean hasUpdate(AppSources.App a) {
        String have = installed(a);
        return have != null && a.latest() != null && AppSources.newer(LibraryStatus.clean(a.latest().version), have);
    }

    /** An app's row: icon, name, and a line under it; returns that line. */
    private TextView appRow(LinearLayout group, AppSources.App a, String detail) {
        ui.separator(group);
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10));
        r.setBackground(ui.ripple());
        r.setOnClickListener(v -> show(a));
        ImageView icon = new ImageView(this);
        GradientDrawable plate = new GradientDrawable();
        plate.setColor(0x22FFFFFF);
        plate.setCornerRadius(ui.dp(10));
        icon.setBackground(plate);
        icon.setClipToOutline(true);
        int px = ui.dp(44);
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(px, px);
        ip.rightMargin = ui.dp(12);
        r.addView(icon, ip);
        AppIcons.load(this, a.iconUrl, icon, px);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView name = new TextView(this);
        name.setText(a.name);
        name.setTextSize(17);
        name.setTextColor(ui.textPrimary);
        name.setSingleLine();
        texts.addView(name);
        TextView d = new TextView(this);
        d.setText(detail);
        d.setTextSize(13);
        d.setTextColor(ui.textSecondary);
        d.setMaxLines(2);
        texts.addView(d);
        r.addView(texts, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        group.addView(r);
        return d;
    }

    /** What iOS's installer last said of an app, for its row; null if nothing. */
    private String stateLine(AppSources.App a) {
        LibraryStatus.Entry e = status == null ? null : status.get(a.bundleId);
        if (e != null && e.busy()) return getString(R.string.library_state_installing, e.version);
        if (e != null && e.failed()) return getString(R.string.library_state_failed, e.version);
        String have = installed(a);
        if (have == null) return null;
        return getString(e != null && e.installed != null ? R.string.library_state_installed : R.string.library_sent, have);
    }

    // ---- the page ----

    private void render() {
        body.removeAllViews();
        progressRows.clear();
        if (!Device.current(this).ios()) {
            ui.paragraph(body, getString(R.string.ipa_phone_only));
            return;
        }
        List<LibraryDownloads.State> downloads = LibraryDownloads.pending(this);
        if (!downloads.isEmpty()) {
            LinearLayout g = ui.card(body, getString(R.string.library_downloads));
            for (LibraryDownloads.State s : downloads) {
                TextView detail = ui.row(g, s.name + " " + s.version, describe(s), v -> confirmCancel(s));
                progressRows.put(s.id, detail);
            }
        }

        List<AppSources.App> apps = allApps();
        status = LibraryStatus.read(this, apps);
        List<AppSources.App> updates = new ArrayList<>();
        for (AppSources.App a : apps) if (hasUpdate(a) && a.matches(query)) updates.add(a);
        if (!updates.isEmpty()) {
            LinearLayout g = ui.card(body, getString(R.string.library_updates, updates.size()));
            for (AppSources.App a : updates) {
                appRow(g, a, getString(R.string.library_update_detail, installed(a), a.latest().version));
            }
            ui.row(g, getString(R.string.library_update_all), null, v -> {
                for (AppSources.App a : updates) download(a, a.latest());
            });
        }

        LinearLayout g = ui.card(body, getString(R.string.library_apps));
        int shown = 0;
        for (AppSources.App a : apps) {
            if (!a.matches(query)) continue;
            AppSources.Version v = a.latest();
            StringBuilder d = new StringBuilder();
            if (!a.developer.isEmpty()) d.append(a.developer).append(" · ");
            d.append(v.version);
            if (v.size > 0) d.append(" · ").append(Setup.bytes(v.size));
            String state = stateLine(a);
            if (state != null) d.append("\n").append(state);
            appRow(g, a, d.toString());
            shown++;
        }
        if (shown == 0) {
            ui.footer(g, getString(refreshing ? R.string.library_loading
                    : query.isEmpty() ? R.string.library_empty : R.string.library_no_match));
        } else if (refreshing) {
            ui.footer(g, getString(R.string.library_loading));
        }

        g = ui.card(body, getString(R.string.library_more));
        ui.row(g, getString(R.string.library_from_url), getString(R.string.library_from_url_detail), v -> fromUrl());
        ui.row(g, getString(R.string.ipa_pick), getString(R.string.library_pick_detail), v -> InstallActivity.pick(this));
        ui.row(g, getString(R.string.ipa_history), getString(R.string.ipa_history_detail),
                v -> { Installer.recover(this); InstallHistory.show(this); });
        File[] kept = LibraryDownloads.dir(this).listFiles();
        long keptBytes = 0;
        if (kept != null) for (File f : kept) keptBytes += f.length();
        if (keptBytes > 0) {
            ui.row(g, getString(R.string.library_clear), Setup.bytes(keptBytes), v -> clearDownloads());
        }

        g = ui.card(body, getString(R.string.library_sources));
        for (String url : AppSources.urls(this)) {
            AppSources.Source s = sources.get(url);
            String name = s != null ? s.name : AppSources.host(url);
            String detail = s == null ? url
                    : s.error != null ? getString(R.string.library_source_error, s.error)
                    : getString(R.string.library_source_apps, s.apps.size(), AppSources.host(url));
            ui.row(g, name, detail, v -> confirmRemove(url, name));
        }
        ui.row(g, getString(R.string.library_add_source), getString(R.string.library_add_source_detail), v -> addSource());
        ui.switchRow(g, getString(R.string.library_daily), getString(R.string.library_daily_detail),
                LibraryUpdateJob.enabled(this), (b, on) -> LibraryUpdateJob.setEnabled(this, on));
        ui.footer(g, getString(R.string.library_note));
    }

    private String describe(LibraryDownloads.State s) {
        switch (s.status) {
            case DownloadManager.STATUS_SUCCESSFUL: return getString(R.string.library_status_done);
            case DownloadManager.STATUS_FAILED: return getString(R.string.library_status_failed);
            case DownloadManager.STATUS_PAUSED: return getString(R.string.library_status_paused, Setup.bytes(s.done));
            case DownloadManager.STATUS_PENDING: return getString(R.string.library_status_pending);
            default:
                return s.total > 0
                        ? getString(R.string.library_status_running, Setup.bytes(s.done), Setup.bytes(s.total),
                                (int) (100 * s.done / s.total))
                        : Setup.bytes(s.done);
        }
    }

    /** Updates the downloads' rows; hands finished ones to the installer. */
    private void pollDownloads() {
        boolean changed = false;
        for (LibraryDownloads.State s : LibraryDownloads.pending(this)) {
            if (s.status == DownloadManager.STATUS_SUCCESSFUL) {
                if (verifying.add(s.id)) {
                    TextView row = progressRows.get(s.id);
                    if (row != null) row.setText(R.string.library_status_verifying);
                    new Thread(() -> {
                        boolean ok = LibraryDownloads.verified(s);
                        main.post(() -> finished(s, ok));
                    }, "library-verify").start();
                }
                continue;
            }
            TextView row = progressRows.get(s.id);
            if (row == null) changed = true;
            else row.setText(describe(s));
        }
        if (changed || progressRows.size() != LibraryDownloads.pending(this).size()) render();
    }

    /** A download checked: to iOS's installer, or thrown away if it is not the file its source named. */
    private void finished(LibraryDownloads.State s, boolean ok) {
        verifying.remove(s.id);
        if (isDestroyed()) return;
        if (!ok) {
            LibraryDownloads.reject(this, s);
            new AlertDialog.Builder(this, R.style.Idroid_Dialog)
                    .setTitle(getString(R.string.library_check_failed, s.name))
                    .setMessage(R.string.library_check_failed_body)
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
        } else if (LibraryDownloads.install(this, s)) {
            Toast.makeText(this, getString(R.string.library_installing, s.name), Toast.LENGTH_SHORT).show();
        } else {
            LibraryDownloads.cancel(this, s.id);
        }
        render();
    }

    // ---- actions ----

    private void show(AppSources.App a) {
        AppSources.Version v = a.latest();
        StringBuilder text = new StringBuilder();
        if (!a.subtitle.isEmpty()) text.append(a.subtitle).append("\n\n");
        text.append(getString(R.string.library_detail_version, v.version));
        if (!v.date.isEmpty()) text.append(" · ").append(v.date.length() > 10 ? v.date.substring(0, 10) : v.date);
        if (v.size > 0) text.append(" · ").append(Setup.bytes(v.size));
        if (!v.minOs.isEmpty()) text.append("\n").append(getString(R.string.library_detail_min_os, v.minOs));
        text.append("\n").append(getString(R.string.library_detail_source, a.source));
        if (!v.notes.isEmpty()) text.append("\n\n").append(v.notes);
        if (!a.description.isEmpty()) text.append("\n\n").append(a.description);

        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(14);
        t.setTextIsSelectable(true);
        t.setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0);
        ScrollView s = new ScrollView(this);
        s.addView(t);
        LibraryStatus.Entry e = status == null ? null : status.get(a.bundleId);
        if (e != null && e.failed() && !e.detail.isEmpty())
            text.insert(0, getString(R.string.library_state_failed, e.version) + ": " + e.detail + "\n\n");
        String sent = installed(a);
        int action = sent == null ? R.string.library_install
                : hasUpdate(a) ? R.string.library_update : R.string.library_reinstall;
        AlertDialog.Builder b = new AlertDialog.Builder(this, R.style.Idroid_Dialog)
                .setTitle(a.name)
                .setView(s)
                .setPositiveButton(action, (d, w) -> download(a, v))
                .setNegativeButton(android.R.string.cancel, null);
        if (a.versions.size() > 1) b.setNeutralButton(R.string.library_other_versions, (d, w) -> versions(a));
        b.show();
    }

    private void versions(AppSources.App a) {
        String[] labels = new String[a.versions.size()];
        for (int i = 0; i < labels.length; i++) {
            AppSources.Version v = a.versions.get(i);
            labels[i] = v.version + (v.date.isEmpty() ? "" : "  (" + (v.date.length() > 10 ? v.date.substring(0, 10) : v.date) + ")");
        }
        new AlertDialog.Builder(this, R.style.Idroid_Dialog)
                .setTitle(a.name)
                .setItems(labels, (d, which) -> download(a, a.versions.get(which)))
                .show();
    }

    private void download(AppSources.App a, AppSources.Version v) {
        long id = LibraryDownloads.start(this, v.url, a.bundleId, v.version, a.name, v.sha256);
        Toast.makeText(this, id < 0 ? getString(R.string.library_status_failed)
                : getString(R.string.library_download_started, a.name), Toast.LENGTH_SHORT).show();
        render();
    }

    private void fromUrl() {
        EditText e = input(getString(R.string.library_url_hint));
        new AlertDialog.Builder(this, R.style.Idroid_Dialog)
                .setTitle(R.string.library_from_url)
                .setView(pad(e))
                .setPositiveButton(R.string.library_install, (d, w) -> {
                    String url = e.getText().toString().trim();
                    if (!url.startsWith("https://") && !url.startsWith("http://")) {
                        Toast.makeText(this, R.string.library_bad_url, Toast.LENGTH_LONG).show();
                        return;
                    }
                    String name = url.substring(url.lastIndexOf('/') + 1);
                    int q = name.indexOf('?');
                    if (q >= 0) name = name.substring(0, q);
                    if (name.isEmpty()) name = "app.ipa";
                    long id = LibraryDownloads.start(this, url, "url." + Integer.toHexString(url.hashCode()), "url", name, "");
                    Toast.makeText(this, id < 0 ? getString(R.string.library_status_failed)
                            : getString(R.string.library_download_started, name), Toast.LENGTH_SHORT).show();
                    render();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void addSource() {
        EditText e = input("https://…");
        new AlertDialog.Builder(this, R.style.Idroid_Dialog)
                .setTitle(R.string.library_add_source)
                .setMessage(R.string.library_add_source_warning)
                .setView(pad(e))
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    if (AppSources.add(this, e.getText().toString())) refresh();
                    else Toast.makeText(this, R.string.library_bad_url, Toast.LENGTH_LONG).show();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void confirmRemove(String url, String name) {
        new AlertDialog.Builder(this, R.style.Idroid_Dialog)
                .setTitle(name)
                .setMessage(url)
                .setPositiveButton(R.string.library_remove_source, (d, w) -> {
                    AppSources.remove(this, url);
                    sources.remove(url);
                    render();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void confirmCancel(LibraryDownloads.State s) {
        new AlertDialog.Builder(this, R.style.Idroid_Dialog)
                .setTitle(s.name)
                .setMessage(describe(s))
                .setPositiveButton(R.string.library_cancel_download, (d, w) -> {
                    LibraryDownloads.cancel(this, s.id);
                    render();
                })
                .setNegativeButton(R.string.library_keep, null)
                .show();
    }

    private void clearDownloads() {
        File[] files = LibraryDownloads.dir(this).listFiles();
        java.util.Set<String> busy = new java.util.HashSet<>();
        for (LibraryDownloads.State s : LibraryDownloads.pending(this)) if (s.path != null) busy.add(s.path);
        if (files != null) for (File f : files) if (!busy.contains(f.getPath())) f.delete();
        render();
    }

    private EditText input(String hint) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setSingleLine();
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        return e;
    }

    private LinearLayout pad(EditText e) {
        LinearLayout l = new LinearLayout(this);
        l.setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0);
        l.addView(e, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        return l;
    }
}
