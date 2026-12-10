package com.aetheria.aura.safety

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.aetheria.aura.agent.AgentLoop
import com.aetheria.aura.agent.AgentLoopController

/**
 * Receives the STOP broadcast sent by the SafetyLayer orb / persistent
 * notification and aborts the running agent loop immediately.
 */
class SafetyStopReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != SafetyLayer.ACTION_STOP) return
        Log.i(TAG, "STOP received from source=${intent.getStringExtra("source")}")
        SafetyLayer.handleStopAction(context, intent)
        AgentLoop.requestAbort()
        AgentLoopController.stopActive()
        try { SafetyLayer.hideOrb(context) } catch (_: Exception) {}
        try {
            context.getSystemService(NotificationManager::class.java)?.cancel(SAFETY_NOTIFICATION_ID)
        } catch (_: Exception) {}
    }

    companion object {
        private const val TAG = "SafetyStopReceiver"
        private const val SAFETY_NOTIFICATION_ID = 1001
    }
}
