package com.aetheria.aura

import android.content.Context
import android.content.SharedPreferences

object AuraPrefs {
    private const val PREFS_NAME = "aura_prefs"
    private const val KEY_MODEL = "active_model"
    private const val KEY_TIER = "model_tier"

    @JvmStatic
    fun init(ctx: Context) {
        prefs = ctx.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    var activeModel: String
        get() = prefs?.getString(KEY_MODEL, "qwen3-vl-4b-instruct-geniex_qairt") ?: "qwen3-vl-4b-instruct-geniex_qairt"
        set(value) {
            val p = prefs ?: return
            p.edit().putString(KEY_MODEL, value).apply()
        }

    var modelTier: String
        get() = prefs?.getString(KEY_TIER, "SMART") ?: "SMART"
        set(value) {
            val p = prefs ?: return
            p.edit().putString(KEY_TIER, value).apply()
        }

    /** True after first-launch permission requests have been made. */
    var permissionsRequested: Boolean
        get() = prefs?.getBoolean(KEY_PERMISSIONS_REQUESTED, false) ?: false
        set(value) {
            val p = prefs ?: return
            p.edit().putBoolean(KEY_PERMISSIONS_REQUESTED, value).apply()
        }

    private const val KEY_PERMISSIONS_REQUESTED = "permissions_requested"

    private var prefs: SharedPreferences? = null
}
