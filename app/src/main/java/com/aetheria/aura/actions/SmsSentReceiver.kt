package com.aetheria.aura.actions

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.Toast

/** SmsManager sent-intent callback. The ONLY place that says "Sent". */
class SmsSentReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "AURA_SMS"
        const val EXTRA_LABEL = "label"
        const val EXTRA_BODY = "body"
        const val EXTRA_NUMBER = "number"
        const val ACTION = "com.aetheria.aura.SMS_SENT"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val label = intent.getStringExtra(EXTRA_LABEL) ?: "contact"
        val body = intent.getStringExtra(EXTRA_BODY) ?: ""
        val number = intent.getStringExtra(EXTRA_NUMBER) ?: ""
        if (resultCode == Activity.RESULT_OK) {
            Log.i(TAG, "sent ok to $label ($number)")
            Toast.makeText(context, "Sent to $label: $body", Toast.LENGTH_LONG).show()
        } else {
            Log.w(TAG, "send failed to $label ($number): resultCode=$resultCode")
            Toast.makeText(context, "SMS failed: error $resultCode", Toast.LENGTH_LONG).show()
        }
    }
}
