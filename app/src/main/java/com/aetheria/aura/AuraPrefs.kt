package com.aetheria.aura

import android.content.Context
import android.content.SharedPreferences

object AuraPrefs {
    private const val PREFS_NAME = "aura_prefs"
    private const val KEY_API_KEY = "nimApiKey"
    private const val KEY_MODEL = "nimModel"

    @JvmStatic
    fun init(ctx: Context) {
        prefs = ctx.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    var nimApiKey: String
        get() = prefs?.getString(KEY_API_KEY, "") ?: ""
        set(value) {
            val p = prefs ?: return
            p.edit().putString(KEY_API_KEY, value).apply()
        }

    var nimModel: String
        get() = prefs?.getString(KEY_MODEL, "nvidia/nemotron-3.5-lightning-30b-a3b") ?: "nvidia/nemotron-3.5-lightning-30b-a3b"
        set(value) {
            val p = prefs ?: return
            p.edit().putString(KEY_MODEL, value).apply()
        }

    private var prefs: SharedPreferences? = null
}
