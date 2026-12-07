package com.aetheria.aura.models

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.aetheria.aura.GenieXInferenceEngine
import com.aetheria.aura.ModelInfo as EngineModelInfo

class ModelManager(
    private val ctx: Context,
    private val prefs: SharedPreferences
) {
    private val TAG = "ModelManager"

    /** Returns false until a real native runtime exists. Never fakes success. */
    suspend fun loadModel(info: ModelInfo): Boolean {
        val engineInfo = EngineModelInfo(
            name = info.name,
            runtimeId = if (info.tier == ModelTier.VISION) "llama_cpp_vlm" else "llama_cpp",
            computeUnit = info.tier.computeUnit,
            isVlm = info.tier == ModelTier.VISION,
            heretic = true,
            quantization = "Q4_K_M",
            mmproj = info.mmprojFile != null
        )
        val ok = GenieXInferenceEngine.loadModel(engineInfo)
        if (ok) prefs.edit().putString("active_model", info.ggufFile).apply()
        return ok
    }

    suspend fun unloadModel() {
        Log.i(TAG, "Unloading current model")
        GenieXInferenceEngine.unloadModel()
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
