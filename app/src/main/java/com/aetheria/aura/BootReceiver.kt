package com.aetheria.aura

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * BootReceiver - Receives boot completed events.
 * 
 * NOTE: Android 14+ blocks starting services from BOOT_COMPLETED withoutFOREGROUND SERVICE permission.
 * Wake word service is now started when Aura is set as HOME, not from boot.
 */
class BootReceiver : BroadcastReceiver() {
    companion object {
        private const val TAG = "AuraBootReceiver"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            Log.i(TAG, "Boot completed - not starting wake word service from boot")
            // Wake word service is started when Aura is HOME via RoleManager
            // This avoids Android 14+ restrictions on boot-started foreground services
        }
    }
}
