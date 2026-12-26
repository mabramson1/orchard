// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.mabramson1.orchard;

import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/**
 * Quick Settings tile "Clipboard to iOS": Android's clipboard text onto iOS's, from the
 * notification shade anywhere. A tile cannot read the clipboard (Android lets only a focused
 * app), so it opens ClipTileActivity, which reads it once it has focus and sends it.
 */
public final class ClipTileService extends TileService {
    @Override
    public void onStartListening() {
        Tile t = getQsTile();
        if (t == null) return;
        boolean ready = Device.current(this) == Device.PHONE && Kernel.hasFirmware(this);
        t.setState(ready ? Tile.STATE_INACTIVE : Tile.STATE_UNAVAILABLE);
        t.updateTile();
    }

    @Override
    public void onClick() {
        Intent i = new Intent(this, ClipTileActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE));
        } else {
            startActivityAndCollapseCompat(i);
        }
    }

    @SuppressWarnings("deprecation")
    private void startActivityAndCollapseCompat(Intent i) {
        startActivityAndCollapse(i);
    }
}
