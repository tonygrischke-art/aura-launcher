package com.aetheria.aura.models

import android.content.Context
import android.content.SharedPreferences
import android.util.Log

/** Manages model loading, unloading, and persistence of user choices.
 *  All models are Heretic/abliterated, GGUF via GenieXInferenceEngine runtime.
 *  RuntimeId: llama_cpp. ComputeUnit: gpu by default; cpu is fallback.
 *  isVlm=true for VISION tier. Never NPU by default.
 */
class ModelManager(
    private val ctx: Context,
    private val prefs: SharedPreferences
) {

    private val TAG = "ModelManager"

    /** Load a model by its ModelInfo, returning whether it was successfully loaded.
     *  Invokes GenieXInferenceEngine.loadModel to load the .gguf file through the
     *  engine's runtime (runtimeId = llama_cpp, computeUnit = gpu by default, never NPU).
     *  isVlm=true for VISION tier models (Qwen3-VL with mmproj).
     *  Persists model state via GenieXInferenceEngine.
     */
    suspend fun loadModel(info: ModelInfo): Boolean {
        return GenieXInferenceEngine.loadModel(info)
    }

    /** Unload the currently loaded model. */
    suspend fun unloadModel() {
        Log.i(TAG, "Unloading current model")
        GenieXInferenceEngine.unloadModel()
        prefs.edit().remove("active_model").apply()
    }

    /** Get the currently active model, or default if none set. */
    fun getActiveModel(): ModelInfo {
        val activeGguf = prefs.getString("active_model", "")
        return ModelCatalog.allCandidates
            .firstOrDefault { it.gufFile == activeGguf }
            ?: ModelCatalog.fastCandidates.firstOrNull()
            ?: ModelInfo(
                name = "Default Fast Model",
                runtimeId = "llama_cpp",
                computeUnit = "gpu",
                isVlm = false,
                heretic = false,
                quantization = "Q4_K_M",
                mmproj = false
            )
    }

    /** Check if the currently loaded model is of the specified tier. */
    fun isTierActive(tier: ModelTier): Boolean {
        return getActiveModel().tier == tier
    }

    /** Persist user's tier preference. */
    fun setPreferredTier(tier: ModelTier) {
        prefs.edit().putString("preferred_tier", tier.toString()).apply()
        Log.i(TAG, "Preferred tier set to: $tier")
    }

    /** Get user's preferred tier, defaults to FAST. */
    fun getPreferredTier(): ModelTier {
        return ModelTier.valueOf(
            prefs.getString("preferred_tier", ModelTier.FAST.toString())
        )
    }
}

/** Extension function for finding the first matching element or default. */
private fun <T> List<T>.firstOrDefault(predicate: (T) -> Boolean, defaultValue: T): T {
    for (item in this) {
        if (predicate(item)) return item
    }
    return defaultValue
}