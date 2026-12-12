// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.mabramson1.orchard;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ContentValues;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.window.OnBackInvokedDispatcher;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * iOS Files: iOS's On My iPhone and its photos and screenshots, from Android. Folders open;
 * a file can be shared to any Android app (IosFileProvider) or saved to Android's Downloads;
 * files picked on Android go into the folder shown (On My iPhone only). Back goes up a folder.
 */
public final class IosFilesActivity extends Activity {
    private static final int PICK = 1;
    private Ui ui;
    private LinearLayout body;
    private TextView title;
    private File base, dir;    // the root shown (On My iPhone or DCIM) and the folder in it; null: the roots
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService thumbs = Executors.newFixedThreadPool(2);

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
        back.setOnClickListener(v -> up());
        bar.addView(back);
        title = new TextView(this);
        title.setTextSize(24);
        title.setTextColor(ui.textPrimary);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setSingleLine();
        bar.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        TextView add = new TextView(this);
        add.setText("+");
        add.setTextSize(30);
        add.setTextColor(ui.accent);
        add.setPadding(ui.dp(12), 0, ui.dp(4), ui.dp(4));
        add.setContentDescription(getString(R.string.files_add));
        add.setOnClickListener(v -> pick());
        bar.addView(add);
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
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::up);
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
    }

    @Override
    protected void onDestroy() {
        thumbs.shutdownNow();
        super.onDestroy();
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        up();
    }

    private void up() {
        if (dir == null) {
            finish();
        } else if (dir.equals(base)) {
            dir = base = null;
            render();
        } else {
            dir = dir.getParentFile();
            render();
        }
    }

    private void render() {
        body.removeAllViews();
        if (!Kernel.hasFirmware(this)) {
            title.setText(R.string.files_title);
            ui.paragraph(body, getString(R.string.ipa_phone_only));
            return;
        }
        if (dir == null) {
            title.setText(R.string.files_title);
            LinearLayout g = ui.card(body, null);
            File mine = IosFiles.onMyPhone(this), photos = IosFiles.photos(this);
            ui.row(g, getString(R.string.files_on_my_phone),
                    getString(mine != null ? R.string.files_on_my_phone_detail : R.string.send_no_files_app), mine == null ? null : v -> open(mine));
            ui.row(g, getString(R.string.files_photos),
                    getString(photos != null ? R.string.files_photos_detail : R.string.files_photos_none), photos == null ? null : v -> open(photos));
            ui.footer(g, getString(R.string.files_note));
            return;
        }
        title.setText(dir.equals(base) ? (base.equals(IosFiles.photos(this))
                ? getString(R.string.files_photos) : getString(R.string.files_on_my_phone)) : dir.getName());
        File[] all = dir.listFiles();
        List<File> items = new ArrayList<>();
        if (all != null) for (File f : all) if (!f.getName().startsWith(".") && IosFiles.inside(this, f)) items.add(f);
        boolean photos = base.equals(IosFiles.photos(this));
        // Folders first by name; files by name, or newest first among photos.
        items.sort((a, b) -> {
            if (a.isDirectory() != b.isDirectory()) return a.isDirectory() ? -1 : 1;
            if (photos && !a.isDirectory()) return Long.compare(b.lastModified(), a.lastModified());
            return a.getName().compareToIgnoreCase(b.getName());
        });
        LinearLayout g = ui.card(body, null);
        if (items.isEmpty()) ui.footer(g, getString(R.string.files_empty));
        for (File f : items) row(g, f);
        if (!photos) ui.footer(g, getString(R.string.files_add_note));
    }

    private void row(LinearLayout g, File f) {
        ui.separator(g);
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(8));
        r.setBackground(ui.ripple());
        r.setOnClickListener(v -> {
            if (f.isDirectory()) open(f);
            else actions(f);
        });
        ImageView icon = new ImageView(this);
        int px = ui.dp(40);
        icon.setScaleType(ImageView.ScaleType.CENTER_CROP);
        icon.setClipToOutline(true);
        android.graphics.drawable.GradientDrawable plate = new android.graphics.drawable.GradientDrawable();
        plate.setColor(0x22FFFFFF);
        plate.setCornerRadius(ui.dp(8));
        icon.setBackground(plate);
        if (f.isDirectory()) icon.setImageResource(R.drawable.nav_library);
        else if (IosFiles.mime(f).startsWith("image/")) thumbnail(f, icon, px);
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(px, px);
        ip.rightMargin = ui.dp(12);
        r.addView(icon, ip);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView name = new TextView(this);
        name.setText(f.getName());
        name.setTextSize(16);
        name.setTextColor(ui.textPrimary);
        name.setSingleLine();
        texts.addView(name);
        TextView d = new TextView(this);
        d.setTextSize(12);
        d.setTextColor(ui.textSecondary);
        String when = DateUtils.getRelativeTimeSpanString(f.lastModified()).toString();
        d.setText(f.isDirectory() ? when : Setup.bytes(f.length()) + " · " + when);
        texts.addView(d);
        r.addView(texts, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        g.addView(r);
    }

    private void thumbnail(File f, ImageView view, int px) {
        view.setTag(f.getPath());
        thumbs.execute(() -> {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getPath(), o);
            int sample = 1;
            while (o.outWidth / (sample * 2) >= px && o.outHeight / (sample * 2) >= px) sample *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            Bitmap b;
            try {
                b = BitmapFactory.decodeFile(f.getPath(), o);
            } catch (RuntimeException | OutOfMemoryError e) {
                b = null;
            }
            Bitmap shown = b;
            if (shown != null) main.post(() -> {
                if (f.getPath().equals(view.getTag())) view.setImageBitmap(shown);
            });
        });
    }

    private void open(File d) {
        if (dir == null) base = d;
        dir = d;
        render();
    }

    private void actions(File f) {
        String[] labels = Build.VERSION.SDK_INT >= 29
                ? new String[] {getString(R.string.files_share), getString(R.string.files_save)}
                : new String[] {getString(R.string.files_share)};
        new AlertDialog.Builder(this, R.style.Idroid_Dialog)
                .setTitle(f.getName())
                .setItems(labels, (d, which) -> {
                    if (which == 0) share(f);
                    else save(f);
                })
                .show();
    }

    private void share(File f) {
        Uri u = IosFileProvider.uri(this, f);
        Intent send = new Intent(Intent.ACTION_SEND)
                .setType(IosFiles.mime(f))
                .putExtra(Intent.EXTRA_STREAM, u)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(ClipData.newRawUri(f.getName(), u));
        startActivity(Intent.createChooser(send, f.getName()));
    }

    /** Into Android's Downloads (MediaStore: no storage permission needed). */
    private void save(File f) {
        Toast.makeText(this, getString(R.string.files_saving, f.getName()), Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            String error = null;
            Uri item = null;
            try {
                ContentValues v = new ContentValues();
                v.put(MediaStore.MediaColumns.DISPLAY_NAME, f.getName());
                v.put(MediaStore.MediaColumns.MIME_TYPE, IosFiles.mime(f));
                v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/iOS");
                v.put(MediaStore.MediaColumns.IS_PENDING, 1);
                item = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                if (item == null) throw new IOException("Downloads refused the file");
                try (InputStream in = new FileInputStream(f); OutputStream out = getContentResolver().openOutputStream(item)) {
                    if (out == null) throw new IOException("cannot write to Downloads");
                    byte[] buf = new byte[1 << 16];
                    for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                }
                v.clear();
                v.put(MediaStore.MediaColumns.IS_PENDING, 0);
                getContentResolver().update(item, v, null, null);
            } catch (IOException | RuntimeException e) {
                error = e.getMessage();
                if (item != null) getContentResolver().delete(item, null, null);
            }
            String why = error;
            main.post(() -> Toast.makeText(this, why == null ? getString(R.string.files_saved, f.getName())
                    : getString(R.string.files_save_failed, why), Toast.LENGTH_LONG).show());
        }, "save-to-downloads").start();
    }

    private void pick() {
        File target = dir;
        if (target == null || base == null || base.equals(IosFiles.photos(this))) {
            File mine = IosFiles.onMyPhone(this);
            if (mine == null) {
                Toast.makeText(this, R.string.send_no_files_app, Toast.LENGTH_LONG).show();
                return;
            }
            base = mine;
            dir = new File(mine, IosFiles.INBOX);
        }
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*")
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        startActivityForResult(i, PICK);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK || result != RESULT_OK || data == null || dir == null) return;
        List<Uri> uris = new ArrayList<>();
        if (data.getClipData() != null) {
            for (int i = 0; i < data.getClipData().getItemCount(); i++) uris.add(data.getClipData().getItemAt(i).getUri());
        } else if (data.getData() != null) {
            uris.add(data.getData());
        }
        File into = dir;
        Toast.makeText(this, getString(R.string.send_copying, uris.size()), Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            int ok = 0;
            for (Uri u : uris) {
                try {
                    IosFiles.copyIn(getApplicationContext(), u, into);
                    ok++;
                } catch (IOException | SecurityException ignored) { }
            }
            int done = ok;
            main.post(() -> {
                Toast.makeText(this, getResources().getQuantityString(R.plurals.send_done, done, done), Toast.LENGTH_SHORT).show();
                if (!isDestroyed()) render();
            });
        }, "files-add").start();
    }
}
