package com.aetheria.aura.overlay

import android.content.Intent
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.util.Log
import com.aetheria.aura.AuraPrefs

/**
 * Quick Settings tile: toggle Eve's floating orb.
 *
 * Restore path after the orb was dismissed (drag-to-X or the in-app switch).
 * ON  -> AuraPrefs.orbEnabled = true, start the orb service (if overlay permission granted).
 * OFF -> AuraPrefs.orbEnabled = false, stop the orb service.
 *
 * If "Display over other apps" is missing, OFF state is shown and tapping the
 * tile opens the Android permission page instead of crashing the service start.
 */
class OrbTileService : TileService() {

    companion object {
        private const val TAG = "AURA_ORB_TILE"
    }

    override fun onStartListening() {
        super.onStartListening()
        AuraPrefs.init(this)
        syncTile()
    }

    override fun onClick() {
        super.onClick()
        AuraPrefs.init(this)
        val next = !AuraPrefs.orbEnabled
        AuraPrefs.orbEnabled = next
        if (next) {
            if (Settings.canDrawOverlays(this)) {
                try {
                    startForegroundService(Intent(this, FloatingOrbService::class.java))
                    Log.i(TAG, "orb enabled from QS tile")
                } catch (e: Exception) {
                    Log.e(TAG, "QS tile failed to start orb: ${e.message}", e)
                }
            } else {
                Log.i(TAG, "QS tile: overlay permission missing; opening permission page")
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    android.net.Uri.parse("package:" + packageName)
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (isLocked) {
                    unlockAndRun { startActivityAndCollapse(intent) }
                } else {
                    startActivityAndCollapse(intent)
                }
            }
        } else {
            try {
                stopService(Intent(this, FloatingOrbService::class.java))
                Log.i(TAG, "orb disabled from QS tile")
            } catch (e: Exception) {
                Log.e(TAG, "QS tile failed to stop orb: ${e.message}", e)
            }
        }
        syncTile()
    }

    private fun syncTile() {
        val tile = qsTile ?: return
        tile.state =
            if (AuraPrefs.orbEnabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "Eve Orb"
        tile.updateTile()
    }
}
