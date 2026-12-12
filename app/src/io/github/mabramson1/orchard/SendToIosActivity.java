// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.mabramson1.orchard;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * "Send to iOS" in Android's share sheet: whatever is shared (photos, PDFs, documents, any
 * file) is copied into iOS's Files app, On My iPhone › From Android (IosFiles). From iOS
 * they can be opened, moved, or saved to Photos like any file there.
 */
public final class SendToIosActivity extends Activity {
    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        List<Uri> uris = uris(getIntent());
        if (uris.isEmpty()) {
            finish();
            return;
        }
        File storage = Kernel.hasFirmware(this) ? IosFiles.onMyPhone(this) : null;
        if (storage == null) {
            new AlertDialog.Builder(this, R.style.Idroid_Dialog)
                    .setTitle(R.string.send_title)
                    .setMessage(Kernel.hasFirmware(this) ? R.string.send_no_files_app : R.string.ipa_phone_only)
                    .setPositiveButton(android.R.string.ok, null)
                    .setOnDismissListener(d -> finish())
                    .show();
            return;
        }
        AlertDialog progress = new AlertDialog.Builder(this, R.style.Idroid_Dialog)
                .setTitle(R.string.send_title)
                .setMessage(getString(R.string.send_copying, uris.size()))
                .setCancelable(false)
                .show();
        Handler main = new Handler(Looper.getMainLooper());
        File inbox = new File(storage, IosFiles.INBOX);
        new Thread(() -> {
            int ok = 0;
            String failure = null;
            for (Uri u : uris) {
                try {
                    IosFiles.copyIn(getApplicationContext(), u, inbox);
                    ok++;
                } catch (IOException | SecurityException e) {
                    failure = e.getMessage();
                }
            }
            final int done = ok;
            final String why = failure;
            main.post(() -> {
                if (isDestroyed()) return;
                progress.dismiss();
                String msg = getResources().getQuantityString(R.plurals.send_done, done, done);
                if (why != null) msg += "\n\n" + getString(R.string.send_some_failed, uris.size() - done, why);
                new AlertDialog.Builder(this, R.style.Idroid_Dialog)
                        .setTitle(R.string.send_title)
                        .setMessage(msg)
                        .setPositiveButton(android.R.string.ok, null)
                        .setNeutralButton(R.string.send_open_ios, (d, w) ->
                                startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)))
                        .setOnDismissListener(d -> finish())
                        .show();
            });
        }, "send-to-ios").start();
    }

    private static List<Uri> uris(Intent i) {
        List<Uri> out = new ArrayList<>();
        if (i == null) return out;
        ClipData clip = i.getClipData();
        if (clip != null) {
            for (int n = 0; n < clip.getItemCount(); n++) {
                Uri u = clip.getItemAt(n).getUri();
                if (u != null && !out.contains(u)) out.add(u);
            }
        }
        if (out.isEmpty()) {
            if (Intent.ACTION_SEND.equals(i.getAction())) {
                Uri u = i.getParcelableExtra(Intent.EXTRA_STREAM);
                if (u != null) out.add(u);
            } else if (Intent.ACTION_SEND_MULTIPLE.equals(i.getAction())) {
                ArrayList<Uri> list = i.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
                if (list != null) out.addAll(list);
            }
        }
        // Only content shared with this app: never a file path of its own (iOS's files included).
        out.removeIf(u -> !"content".equals(u.getScheme()));
        return out;
    }
}
