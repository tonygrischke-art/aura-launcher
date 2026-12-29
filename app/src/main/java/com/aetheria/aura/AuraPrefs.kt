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

    /** Whether voice input is enabled. Default true. */
    var voiceEnabled: Boolean
        get() = prefs?.getBoolean(KEY_VOICE_ENABLED, true) ?: true
        set(value) {
            val p = prefs ?: return
            p.edit().putBoolean(KEY_VOICE_ENABLED, value).apply()
        }

    /** Web search API key (stored in app-private prefs, never logged). Default empty. */
    var webSearchKey: String
        get() = prefs?.getString(KEY_WEB_SEARCH_KEY, "") ?: ""
        set(value) {
            val p = prefs ?: return
            p.edit().putString(KEY_WEB_SEARCH_KEY, value).apply()
        }

    /** Autonomy level: "low" = ask before every action, "high" = act on confirmed commands only. Default "low". */
    var autonomyLevel: String
        get() = prefs?.getString(KEY_AUTONOMY_LEVEL, "low") ?: "low"
        set(value) {
            val p = prefs ?: return
            p.edit().putString(KEY_AUTONOMY_LEVEL, value).apply()
        }

    /** Whether Shizuku is configured/available. Default false. */
    var shizukuEnabled: Boolean
        get() = prefs?.getBoolean(KEY_SHIZUKU_ENABLED, false) ?: false
        set(value) {
            val p = prefs ?: return
            p.edit().putBoolean(KEY_SHIZUKU_ENABLED, value).apply()
        }

    private const val KEY_PERMISSIONS_REQUESTED = "permissions_requested"
    private const val KEY_VOICE_ENABLED = "voice_enabled"
    private const val KEY_WEB_SEARCH_KEY = "web_search_key"
    private const val KEY_AUTONOMY_LEVEL = "autonomy_level"
    private const val KEY_SHIZUKU_ENABLED = "shizuku_enabled"

    private var prefs: SharedPreferences? = null
}
