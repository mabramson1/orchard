// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.mabramson1.orchard;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/**
 * "Send to iOS" for text: in the menu Android shows over selected text in any app
 * (ACTION_PROCESS_TEXT), and in the share sheet for shared text. The text goes onto iOS's
 * clipboard through iDroid Assistant (GuestClipboard.send), ready to paste there. Nothing of its
 * own shows; a toast says how it went. The text is the user's choice, picked in the other app:
 * this reads no clipboard.
 */
public final class ClipToIosActivity extends Activity {
    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        Intent i = getIntent();
        CharSequence text = null;
        if (i != null && Intent.ACTION_PROCESS_TEXT.equals(i.getAction())) {
            text = i.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT);
        } else if (i != null && Intent.ACTION_SEND.equals(i.getAction())) {
            text = i.getCharSequenceExtra(Intent.EXTRA_TEXT);
        }
        if (text == null || Device.current(this) != Device.PHONE || !Kernel.hasFirmware(this)) {
            android.widget.Toast.makeText(this, R.string.clip_failed, android.widget.Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        GuestClipboard.send(this, text.toString(), this::finish);
    }
}
