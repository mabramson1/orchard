// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.mabramson1.orchard;

import android.app.AlertDialog;
import android.os.Handler;
import android.os.Looper;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.view.ContextThemeWrapper;

/**
 * Quick Settings tile "Shut down iOS": Settings' "Shut down all instances" from the
 * notification shade, after a confirmation. On (lit) while a system runs in this app.
 */
public final class ShutdownTileService extends TileService {
    private static volatile boolean busy;

    @Override
    public void onStartListening() {
        update();
    }

    private void update() {
        Tile t = getQsTile();
        if (t == null) return;
        t.setState(busy ? Tile.STATE_UNAVAILABLE : Kernel.started() ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        t.updateTile();
    }

    @Override
    public void onClick() {
        if (busy) return;
        if (DownloadService.running()) {
            android.widget.Toast.makeText(this, R.string.settings_device_busy, android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        AlertDialog d = new AlertDialog.Builder(new ContextThemeWrapper(this, android.R.style.Theme_DeviceDefault_Dialog_Alert))
                .setTitle(R.string.settings_shutdown_all_confirm)
                .setMessage(R.string.settings_shutdown_all_confirm_detail)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.settings_shutdown_all_action, (dialog, which) -> shutDown())
                .create();
        showDialog(d);
    }

    private void shutDown() {
        busy = true;
        update();
        LocationLink.stop(this);
        android.content.Context app = getApplicationContext();
        new Thread(() -> {
            Kernel.shutdownAll(app);
            new Handler(Looper.getMainLooper()).post(() -> {
                MainActivity.closeTask();
                // As Settings does: end the process once its activities are gone, so Android
                // can take back all of its memory.
                new Handler(Looper.getMainLooper()).postDelayed(
                        () -> android.os.Process.killProcess(android.os.Process.myPid()), 300);
            });
        }, "tile-shutdown").start();
    }
}
