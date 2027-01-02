package com.aetheria.aura

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

object AuraPrefs {
    private const val PREFS_NAME = "aura_prefs"
    private const val KEY_MODEL = "active_model"
    private const val KEY_TIER = "model_tier"

    @JvmStatic
    fun init(ctx: Context) {
        prefs = ctx.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        migratePlaintextWebSearchKey()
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

    /** Web search API key. Encrypted at rest via Android Keystore AES/GCM. Never logged. */
    var webSearchKey: String
        get() {
            val p = prefs ?: return ""
            val enc = p.getString(KEY_WEB_SEARCH_KEY_ENC, null) ?: return ""
            return decrypt(enc).orEmpty()
        }
        set(value) {
            val p = prefs ?: return
            if (value.isBlank()) {
                p.edit().remove(KEY_WEB_SEARCH_KEY_ENC).apply()
            } else {
                p.edit().putString(KEY_WEB_SEARCH_KEY_ENC, encrypt(value)).apply()
            }
        }

    /** Migrate any legacy plaintext web search key to encrypted storage, then delete it. */
    private fun migratePlaintextWebSearchKey() {
        val p = prefs ?: return
        val legacy = p.getString(KEY_WEB_SEARCH_KEY_LEGACY, null)
        if (legacy.isNullOrBlank()) return
        try {
            p.edit()
                .putString(KEY_WEB_SEARCH_KEY_ENC, encrypt(legacy))
                .remove(KEY_WEB_SEARCH_KEY_LEGACY)
                .apply()
        } catch (e: Exception) {
            android.util.Log.w("AURA_PREFS", "webSearchKey migration failed: ${e.message}")
        }
    }

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        ks.getEntry(KEY_STORE_ALIAS, null)?.let { entry ->
            return (entry as KeyStore.SecretKeyEntry).secretKey
        }
        val spec = KeyGenParameterSpec.Builder(
            KEY_STORE_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .build()
        val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        kg.init(spec)
        return kg.generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv // 12 bytes
        val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(iv + ct, Base64.NO_WRAP)
    }

    private fun decrypt(payload: String): String? {
        return try {
            val bytes = Base64.decode(payload, Base64.NO_WRAP)
            if (bytes.size < 13) return null
            val iv = bytes.copyOfRange(0, 12)
            val ct = bytes.copyOfRange(12, bytes.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(ct), Charsets.UTF_8)
        } catch (e: Exception) {
            null
        }
    }

    /** Autonomy level: "low" = ask before every action, "high" = act on confirmed commands only. Default "low". */
    var autonomyLevel: String
        get() = prefs?.getString(KEY_AUTONOMY_LEVEL, "low") ?: "low"
        set(value) {
            val p = prefs ?: return
            p.edit().putString(KEY_AUTONOMY_LEVEL, value).apply()
        }

    /** Whether the floating orb is enabled. Default true. */
    var orbEnabled: Boolean
        get() = prefs?.getBoolean(KEY_ORB_ENABLED, true) ?: true
        set(value) {
            val p = prefs ?: return
            p.edit().putBoolean(KEY_ORB_ENABLED, value).apply()
        }

    /** Whether Shizuku is configured/available. Default false. */
    var shizukuEnabled: Boolean
        get() = prefs?.getBoolean(KEY_SHIZUKU_ENABLED, false) ?: false
        set(value) {
            val p = prefs ?: return
            p.edit().putBoolean(KEY_SHIZUKU_ENABLED, value).apply()
        }

    private const val KEY_STORE_ALIAS = "aura_websearch_key_aes_gcm"
    private const val KEY_PERMISSIONS_REQUESTED = "permissions_requested"
    private const val KEY_VOICE_ENABLED = "voice_enabled"
    private const val KEY_WEB_SEARCH_KEY_LEGACY = "web_search_key"
    private const val KEY_WEB_SEARCH_KEY_ENC = "web_search_key_enc"
    private const val KEY_AUTONOMY_LEVEL = "autonomy_level"
    private const val KEY_SHIZUKU_ENABLED = "shizuku_enabled"
    private const val KEY_ORB_ENABLED = "orb_enabled"

    /** Rail Edit trigger zone (window-y px, reported by the launcher via onGloballyPositioned).
     *  The floating orb must never rest on top of it. -1 = unknown (no clamp). */
    var railEditTopPx: Float
        get() = prefs?.getFloat(KEY_RAIL_EDIT_TOP, -1f) ?: -1f
        private set(value) {
            prefs?.edit()?.putFloat(KEY_RAIL_EDIT_TOP, value)?.apply()
        }

    var railEditBottomPx: Float
        get() = prefs?.getFloat(KEY_RAIL_EDIT_BOTTOM, -1f) ?: -1f
        private set(value) {
            prefs?.edit()?.putFloat(KEY_RAIL_EDIT_BOTTOM, value)?.apply()
        }

    fun setRailEditZone(topPx: Float, bottomPx: Float) {
        if (topPx < 0f || bottomPx <= topPx) return
        if (kotlin.math.abs(topPx - railEditTopPx) < 4f && kotlin.math.abs(bottomPx - railEditBottomPx) < 4f) return
        // One atomic edit so the orb never reads a half-updated zone.
        prefs?.edit()?.putFloat(KEY_RAIL_EDIT_TOP, topPx)?.putFloat(KEY_RAIL_EDIT_BOTTOM, bottomPx)?.apply()
    }

    private const val KEY_RAIL_EDIT_TOP = "rail_edit_top"
    private const val KEY_RAIL_EDIT_BOTTOM = "rail_edit_bottom"

    private var prefs: SharedPreferences? = null
}
