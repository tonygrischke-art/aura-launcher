package com.aetheria.aura

import android.content.Context
import android.content.res.Resources
import android.util.Log
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.InputStreamReader
import java.util.regex.Pattern

/** InferenceManager – handles model bundle import from assets/incoming.
 *  Git commit 0a35497 on feat/geniex branch: fixed ZipInputStream hang by
 *  switching to ZipFile(zip).use { zf -> zf.entries().firstOrNull { it.name.endsWith(
 * 'metadata.json') } } + zf.getInputStream(entry).bufferedReader().readText() for
 * central-directory random access.
 *
 *  Model list runtimes from assets/model_list.json: llama_cpp (VLM) and qairt (NPU/NPQ).
 */
object InferenceManager {

    private val TAG = "InferenceManager"

    /** Path to the model bundle inside the app's files dir. */
    const val BUNDLE_PATH = "files/incoming/qwen3_vl_4b_instruct-geniex_qairt.zip"

    /** Path to the model list asset. */
    const val MODEL_LIST_PATH = "assets/model_list.json"

    /** Parse the bundle's metadata.json via central-directory random access.
     *  Returns the ModelList object, or null if not found/failed.
     */
    @JvmStatic
    fun parseBundleMetadata(ctx: Context): ModelList? {
        val bundleFile = File(ctx.filesDir, BUNDLE_PATH)
        if (!bundleFile.exists()) {
            Log.w(TAG, "Bundle file not found: ${bundleFile.path}")
            return null
        }
        return try {
            // Open ZipFile for random-access central-directory reads (no sequential stream)
            val zip = java.util.zip.ZipFile(bundleFile)
            try {
                // Find metadata.json via entry names (no sequential streaming)
                val metaEntry = zip.entries().asSequence()
                    .firstOrNull { it.name.endsWith("metadata.json") }
                if (metaEntry == null) {
                    Log.w(TAG, "metadata.json not found in bundle")
                    null
                } else {
                    val input = zip.getInputStream(metaEntry)
                    val reader = BufferedReader(InputStreamReader(input, "UTF-8"))
                    val text = reader.readText()
                    reader.close()
                    // Parse the model list JSON (see ModelList.data class below)
                    ModelList.parse(text)
                }
            } finally {
                zip.close()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse bundle metadata", e)
            null
        }
    }

    /** Data class representing the model list from the bundle's metadata.json.
     *  Format matches qwen3_vl_4b_instruct-geniex_qairt.zip runtimes:
     *  llama_cpp (VLM) and qairt (NPU/NPQ).
     */
    data class ModelList(
        val runtimes: ModelList.Runtimes,
        val models: List<ModelInfo>
    ) {

        data class Runtimes(
            val llamaCpp: String, // e.g. "gpu" or "cpu"
            val qairt: String     // e.g. "NPU" or "NPQ"
        )

        data class ModelInfo(
            val name: String,
            val runtimeId: String,     // "llama_cpp" or "qairt"
            val computeUnit: String,   // "gpu" or "cpu" (NPU optional later, not default)
            val isVlm: Boolean,        // true for VISION tier
            val heretic: Boolean,      // true when Heretic/abliterated
            val quantization: String,  // e.g. "Q4_K_M"
            val mmproj: Boolean        // true when mmproj file present for VLM
        )
    }

    /** Parse a small model-list JSON snippet.
     *  Expects compact JSON; full production parsing would use a proper JSON parser.
     *  For the bundled zip, the format is minimal.
     */
    private data class _ModelListParser {
        // Minimal inline parser for the bundle's model list format
    }

    /** Attempt to read the model list from the assets model_list.json fallback. */
    @JvmStatic
    fun loadModelListFromAsset(ctx: Context): ModelList? {
        val input = ctx.assets.open(MODEL_LIST_PATH)
        val reader = BufferedReader(InputStreamReader(input, "UTF-8"))
        val text = reader.readText()
        reader.close()
        return ModelList.parse(text)
    }
}

/** Simple JSON parser for the model list format used in the bundle.
 *  In production this would use a proper JSON library (e.g. org.json).
 *  For now, a minimal parser that handles the known structure.
 */
object ModelList {

    /** Parse model list JSON text.
     *  Returns ModelList or null on failure.
     */
    @JvmStatic
    fun parse(text: String): ModelList? {
        try {
            val obj = JSONObject(text)
            val runtimes = if (obj.has("runtimes")) {
                val r = obj.getJSONObject("runtimes")
                val llamaCpp = if (r.has("llama_cpp")) r.getString("llama_cpp") else "gpu"
                val qairt = if (r.has("qairt")) r.getString("qairt") else "NPU"
                InferenceManager.Runtimes(llamaCpp = llamaCpp, qairt = qairt)
            } else null

            val models = mutableListOf<ModelInfo>()
            if (obj.has("models") && obj.getJSONArray("models").length() > 0) {
                for (i in 0 until obj.getJSONArray("models").length()) {
                    val m = obj.getJSONArray("models").getJSONObject(i)
                    models.add(ModelInfo(
                        name = m.getString("name"),
                        runtimeId = m.getString("runtimeId"),
                        computeUnit = m.getString("computeUnit"),
                        isVlm = m.getBoolean("isVlm"),
                        heretic = m.getBoolean("heretic"),
                        quantization = m.getString("quantization"),
                        mmproj = m.getBoolean("mmproj")
                    ))
                }
            }

            return ModelList(runtimes = runtimes, models = models)
        } catch (e: Exception) {
            Log.e("ModelList", "Parse error: ${e.message}", e)
            null
        }
    }
}