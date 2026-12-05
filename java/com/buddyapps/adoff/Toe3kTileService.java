package com.buddyapps.adoff;

import android.app.PendingIntent;
import android.content.Intent;
import android.net.VpnService;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/**
 * Android Quick Settings Tile for 1-tap TOE3K Pro ad-blocking toggle.
 */
public class Toe3kTileService extends TileService {

    @Override
    public void onStartListening() {
        super.onStartListening();
        syncTile();
    }

    @Override
    public void onClick() {
        super.onClick();
        if (AdBlockVpnService.active) {
            Intent stop = new Intent(this, AdBlockVpnService.class);
            stop.setAction(AdBlockVpnService.ACTION_STOP);
            startService(stop);
            setTileState(false);
            return;
        }

        Intent prep = null;
        try {
            prep = VpnService.prepare(this);
        } catch (Throwable ignored) {}

        if (prep == null) {
            Intent start = new Intent(this, AdBlockVpnService.class);
            start.setAction(AdBlockVpnService.ACTION_START);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(start);
            else startService(start);
            setTileState(true);
        } else {
            Intent open = new Intent(this, MainActivity.class);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            open.putExtra("request_vpn", true);
            if (Build.VERSION.SDK_INT >= 34) {
                PendingIntent pi = PendingIntent.getActivity(this, 10, open,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                startActivityAndCollapse(pi);
            } else {
                startActivityAndCollapse(open);
            }
        }
    }

    private void syncTile() {
        setTileState(AdBlockVpnService.active);
    }

    private void setTileState(boolean active) {
        Tile tile = getQsTile();
        if (tile == null) return;
        tile.setState(active ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.setLabel("TOE3K");
        if (Build.VERSION.SDK_INT >= 29) {
            tile.setSubtitle(active ? "ບລັອກ " + AdBlockVpnService.blockedCount : "ປິດຢູ່");
        }
        tile.updateTile();
    }
}
