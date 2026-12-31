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

    private var prefs: SharedPreferences? = null
}
