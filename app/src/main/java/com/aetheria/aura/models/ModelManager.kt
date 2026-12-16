package com.aetheria.aura.models

import android.content.Context
import android.content.SharedPreferences
import android.util.Log

class ModelManager(
    private val ctx: Context,
    private val prefs: SharedPreferences
) {
    private val TAG = "ModelManager"

    /**
     * Chat19 pins the model: the staged GenieX Qwen3-1.7B QAIRT bundle
     * (see com.aetheria.aura.geniex.GenieXInferenceEngine). Model switching is
     * disabled this build — the catalog UI stays, but loading returns false
     * with a log line instead of pretending to swap.
     */
    suspend fun loadModel(info: ModelInfo): Boolean {
        Log.i(TAG, "loadModel(${info.name}) refused: model is pinned to the GenieX Qwen3-1.7B bundle")
        return false
    }

    suspend fun unloadModel() {
        Log.i(TAG, "unloadModel: model is pinned; nothing to unload")
        prefs.edit().remove("active_model").apply()
    }

    fun getActiveModel(): ModelInfo {
        val gguf = prefs.getString("active_model", "") ?: ""
        return ModelCatalog.allCandidates.firstOrNull { it.ggufFile == gguf }
            ?: ModelCatalog.fastCandidates.first()
    }

    fun isTierActive(tier: ModelTier): Boolean = getActiveModel().tier == tier

    fun setPreferredTier(tier: ModelTier) {
        prefs.edit().putString("preferred_tier", tier.name).apply()
    }

    fun getPreferredTier(): ModelTier {
        val n = prefs.getString("preferred_tier", ModelTier.FAST.name) ?: ModelTier.FAST.name
        return try { ModelTier.valueOf(n) } catch (e: IllegalArgumentException) { ModelTier.FAST }
    }
}
