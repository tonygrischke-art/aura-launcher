package com.aetheria.aura

import android.content.Context
import android.util.Log
import com.aetheria.aura.actions.AuraAction
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipFile

/** Model list parsed from a bundle's metadata.json or assets/model_list.json. */
data class ModelList(
    val runtimes: ModelList.Runtimes?,
    val models: List<ModelInfo>
) {
    data class Runtimes(val llamaCpp: String, val qairt: String)

    companion object {
        @JvmStatic
        fun parse(text: String): ModelList? {
            return try {
                val obj = JSONObject(text)
                val runtimes = obj.optJSONObject("runtimes")?.let {
                    ModelList.Runtimes(
                        llamaCpp = it.optString("llama_cpp", "gpu"),
                        qairt = it.optString("qairt", "NPU")
                    )
                }
                val arr = obj.optJSONArray("models")
                val models = mutableListOf<ModelInfo>()
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val m = arr.getJSONObject(i)
                        models.add(
                            ModelInfo(
                                name = m.getString("name"),
                                runtimeId = m.optString("runtimeId", "llama_cpp"),
                                computeUnit = m.optString("computeUnit", "gpu"),
                                isVlm = m.optBoolean("isVlm", false),
                                heretic = m.optBoolean("heretic", false),
                                quantization = m.optString("quantization", ""),
                                mmproj = m.optBoolean("mmproj", false)
                            )
                        )
                    }
                }
                ModelList(runtimes, models)
            } catch (e: Exception) {
                Log.e("ModelList", "Parse error: ${e.message}", e)
                null
            }
        }
    }
}


/** Model bundle import and the app-facing inference entry point. */
object InferenceManager {

    private const val TAG = "InferenceManager"
    const val BUNDLE_PATH = "incoming/qwen3_vl_4b_instruct-geniex_qairt.zip"
    const val MODEL_LIST_ASSET = "model_list.json"

    /** Delegates to the engine. Returns Unknown until a real runtime exists. */
    @JvmStatic
    fun generateResponse(prompt: String): AuraAction = GenieXInferenceEngine.generateResponse(prompt)

    @JvmStatic
    fun parseBundleMetadata(ctx: Context): ModelList? {
        val bundle = File(ctx.filesDir, BUNDLE_PATH)
        if (!bundle.exists()) {
            Log.w(TAG, "Bundle file not found: ${bundle.path}")
            return null
        }
        return try {
            ZipFile(bundle).use { zip ->
                // Exact name or a single path suffix: a loose endsWith("metadata.json")
                // would also match e.g. "not-metadata.json" or "xmetadata.json".
                val entry = zip.entries().asSequence()
                    .firstOrNull { it.name == "metadata.json" || it.name.endsWith("/metadata.json") }
                if (entry == null) {
                    Log.w(TAG, "metadata.json not found in bundle")
                    null
                } else {
                    ModelList.parse(zip.getInputStream(entry).bufferedReader().use { it.readText() })
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse bundle metadata", e)
            null
        }
    }

    @JvmStatic
    fun loadModelListFromAsset(ctx: Context): ModelList? {
        return try {
            ModelList.parse(ctx.assets.open(MODEL_LIST_ASSET).bufferedReader().use { it.readText() })
        } catch (e: Exception) {
            Log.w(TAG, "No model list asset: ${e.message}")
            null
        }
    }
}