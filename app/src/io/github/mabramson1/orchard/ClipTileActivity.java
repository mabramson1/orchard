// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.mabramson1.orchard;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.os.Bundle;
import android.widget.Toast;

/**
 * ClipTileService's step that can read the clipboard: invisible, it waits for focus (Android
 * gives the clipboard only to the focused app), reads the text once and hands it to
 * GuestClipboard.send, then closes.
 */
public final class ClipTileActivity extends Activity {
    private boolean done;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (Device.current(this) != Device.PHONE || !Kernel.hasFirmware(this)) {
            Toast.makeText(this, R.string.clip_failed, Toast.LENGTH_SHORT).show();
            finish();
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (!hasFocus || done || isFinishing()) return;
        done = true;
        ClipboardManager m = getSystemService(ClipboardManager.class);
        ClipData clip = m.getPrimaryClip();
        CharSequence text = clip != null && clip.getItemCount() > 0 ? clip.getItemAt(0).coerceToText(this) : null;
        GuestClipboard.send(this, text == null ? null : text.toString(), this::finish);
    }
}
