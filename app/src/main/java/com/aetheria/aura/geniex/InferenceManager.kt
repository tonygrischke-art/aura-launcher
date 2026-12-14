package com.aetheria.aura.geniex

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import timber.log.Timber

/**
 * Manages the local inference lifecycle using GenieX (Qualcomm AI Engine Direct + llama.cpp).
 * No remote Hermes fallback - purely on-device.
 */
class InferenceManager private constructor(
    private val context: Context
) {
    private val modelScope = CoroutineScope(Dispatchers.IO + Job())
    private var genieXEngine: GenieXInferenceEngine? = null
    private var isInitialized = false
    private var initError: String? = null

    /**
     * Model import/load progress for the UI.
     * -1 idle | 0..100 import percent | 101 loading model into runtime |
     * 102 model ready | 103 load failed (see getLoadError()).
     */
    val modelProgress = kotlinx.coroutines.flow.MutableStateFlow(-1)
    @Volatile private var loadError: String? = null
    fun getLoadError(): String? = loadError

    companion object {
        @Volatile
        private var INSTANCE: InferenceManager? = null

        fun getInstance(context: Context): InferenceManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: InferenceManager(context.applicationContext).also { INSTANCE = it }
            }
        }

        fun initialize(context: Context): InferenceManager {
            return getInstance(context).also { it.initialize() }
        }
    }

    private fun initialize() {
        modelScope.launch {
            try {
                Timber.tag("InferenceManager").i("InferenceManager.initialize() entry")
                Timber.tag("InferenceManager").i("Initializing GenieX inference...")
                genieXEngine = GenieXInferenceEngine.initialize(context, modelScope) { backend ->
                    Timber.tag("InferenceManager").i("Active backend: $backend")
                }
                isInitialized = true
                initError = null
                Timber.tag("InferenceManager").i("GenieX inference ready")
                autoLoadIfBundlePresent()
            } catch (e: Exception) {
                Timber.tag("InferenceManager").e(e, "Failed to initialize GenieX inference: ${e.message}")
                isInitialized = false
                initError = e.message ?: "Unknown initialization error"
            }
        }
    }

    /**
     * If a model bundle zip was staged in filesDir/incoming, import and load it
     * automatically on startup (QNN/NPU first).
     */
    private fun autoLoadIfBundlePresent() {
        val zip = bundledModelZip()
        if (zip == null) {
            Timber.tag("InferenceManager").i("autoLoad: no bundle zip in ${context.filesDir}/incoming")
            return
        }
        if (genieXEngine?.isModelLoaded() == true) {
            Timber.tag("InferenceManager").i("autoLoad: model already loaded, skipping")
            return
        }
        modelScope.launch {
            Timber.tag("InferenceManager").i("autoLoad: importing staged bundle ${zip.name}")
            val meta = readBundleMetadata(zip)
            importAndLoadModel(
                modelName = meta?.first ?: "qwen3_vl_4b_instruct",
                precision = meta?.second ?: "w4a16",
                localPath = zip.absolutePath,
                runtimeId = "qairt",
                computeUnit = "npu",
                isVlm = true
            )
        }
    }

    /**
     * Scan filesDir/incoming for a staged *.zip model bundle.
     */
    fun bundledModelZip(): java.io.File? {
        val dir = java.io.File(context.filesDir, "incoming")
        val zips = dir.listFiles { f -> f.isFile && f.name.endsWith(".zip") }
            ?.sortedByDescending { it.length() }
            ?: emptyList()
        return zips.firstOrNull()
    }

    /**
     * Read (model_id, precision) from the bundle's metadata.json without full extraction.
     * Returns null if the archive layout is unexpected.
     */
    private fun readBundleMetadata(zip: java.io.File): Pair<String, String>? {
        return try {
            java.util.zip.ZipFile(zip).use { zf ->
                val entry = zf.entries().asSequence()
                    .firstOrNull { it.name == "metadata.json" || it.name.endsWith("/metadata.json") }
                if (entry != null) {
                    val text = java.io.InputStreamReader(zf.getInputStream(entry)).readText()
                    val obj = kotlinx.serialization.json.Json.parseToJsonElement(text).jsonObject
                    val id = obj["model_id"]?.jsonPrimitive?.content
                    val precRaw = obj["precision"]?.jsonPrimitive?.content // e.g. PRECISION_W4A16
                    val prec = precRaw?.removePrefix("PRECISION_")?.lowercase()
                    Timber.tag("InferenceManager").i("bundle metadata: model_id=$id precision=$prec")
                    if (id != null) Pair(id, prec ?: "w4a16") else null
                } else null
            }
        } catch (e: Exception) {
            Timber.tag("InferenceManager").w("metadata.json read failed: ${e.message}")
            null
        }
    }

    /**
     * Import a staged local bundle into the SDK registry and load it into a runtime.
     * Tries VLM first, then plain LLM against the same bundle (same runtime/compute unit).
     */
    suspend fun importAndLoadModel(
        modelName: String = "",
        precision: String = "",
        localPath: String,
        runtimeId: String = "qairt",
        computeUnit: String = "npu",
        isVlm: Boolean = true
    ): Boolean {
        val engine = genieXEngine
        if (engine == null) {
            loadError = "GenieX engine not initialized"
            modelProgress.value = 103
            return false
        }
        loadError = null
        modelProgress.value = 0

        // Resolve name/precision from the bundle metadata when not provided.
        var effectiveName = modelName
        var effectivePrecision = precision
        if (effectiveName.isBlank() && localPath.endsWith(".zip")) {
            val meta = readBundleMetadata(java.io.File(localPath))
            effectiveName = meta?.first ?: "qwen3_vl_4b_instruct"
            effectivePrecision = meta?.second ?: "w4a16"
            Timber.tag("InferenceManager").i("bundle metadata: name=$effectiveName precision=$effectivePrecision")
        }
        try {
            val imported = engine.importLocalModel(effectiveName, effectivePrecision, localPath, isVlm = isVlm) { pct ->
                modelProgress.value = pct.coerceIn(0, 100)
            }
            if (!imported) {
                loadError = "LOCALFS import failed (see logcat for native error)"
                modelProgress.value = 103
                return false
            }

            // Resolve the name the registry actually registered.
            var regName = effectiveName
            val paths = engine.getModelPathsOrNull(regName)
            if (paths == null) {
                val registered = engine.listRegisteredModels()
                Timber.tag("InferenceManager").i("registry contains: $registered")
                regName = registered.firstOrNull { it.contains(effectiveName.substringBefore("_"), ignoreCase = true) }
                    ?: registered.firstOrNull()
                    ?: effectiveName
                Timber.tag("InferenceManager").i("resolved registered name: $regName")
            }

            modelProgress.value = 101
            Timber.tag("InferenceManager").i("Loading model '$regName' runtime=$runtimeId computeUnit=$computeUnit")
            var loaded = try {
                engine.loadModel(regName, runtimeId, computeUnit, isVlm = isVlm)
            } catch (e: Exception) {
                Timber.tag("InferenceManager").e(e, "VLM load failed: ${e.message}")
                false
            }
            if (!loaded && isVlm) {
                Timber.tag("InferenceManager").w("VLM load failed, retrying same bundle as plain LLM")
                loaded = try {
                    engine.loadModel(regName, runtimeId, computeUnit, isVlm = false)
                } catch (e: Exception) {
                    Timber.tag("InferenceManager").e(e, "LLM load failed: ${e.message}")
                    false
                }
            }
            if (!loaded) {
                loadError = "Model load failed on $runtimeId/$computeUnit (see logcat for exact error)"
                modelProgress.value = 103
                return false
            }
            modelProgress.value = 102
            Timber.tag("InferenceManager").i("Model loaded: $regName on $runtimeId/$computeUnit")
            return true
        } catch (e: Exception) {
            Timber.tag("InferenceManager").e(e, "importAndLoadModel failed")
            loadError = "${e.javaClass.simpleName}: ${e.message}"
            modelProgress.value = 103
            return false
        }
    }

    suspend fun waitForInitialization(timeoutMs: Long = 30000): Boolean {
        val startTime = System.currentTimeMillis()
        while (!isInitialized && (System.currentTimeMillis() - startTime) < timeoutMs) {
            kotlinx.coroutines.delay(100)
        }
        return isInitialized
    }

    fun getInitError(): String? = initError
    fun isInitFailed(): Boolean = initError != null

    /**
     * Generate response using local GenieX only.
     */
    suspend fun generateResponse(
        prompt: String,
        image: Bitmap? = null
    ): InferenceResult {
        // Try local only - no remote fallback
        val modelLoaded = genieXEngine!!.isModelLoaded()
                val vlmLoaded = genieXEngine!!.isVlmLoaded()
                Timber.tag("InferenceManager").i("DEBUG: modelLoaded=$modelLoaded, vlmLoaded=$vlmLoaded, image==null=${image == null}")
                if (isInitialized && genieXEngine != null && (modelLoaded || (vlmLoaded && image == null))) {
            try {
                Timber.tag("InferenceManager").i("Running local GenieX inference...")
                val result = when {
                    image != null && vlmLoaded -> {
                        val tempFile = saveBitmapToTempFile(image)
                        genieXEngine!!.generateWithImage(tempFile.absolutePath, prompt)
                    }
                    vlmLoaded && image == null -> {
                        // VLM in text-only mode: try text generation first
                        genieXEngine!!.generateText(prompt)
                    }
                    else -> {
                        // LLM mode (no VLM or VLM failed earlier)
                        genieXEngine!!.generateText(prompt)
                    }
                }
                if (!result.isError) {
                    return InferenceResult(
                        text = result.text,
                        backend = result.backend,
                        computeUnit = result.computeUnit,
                        latencyMs = result.latencyMs,
                        ttftMs = result.ttftMs,
                        tokensPerSec = result.tokensPerSec,
                        tokensGenerated = result.tokensGenerated
                    )
                }
                Timber.tag("InferenceManager").w("Local inference error: ${result.text}")
                return InferenceResult(
                    text = result.text,
                    backend = result.backend,
                    computeUnit = result.computeUnit,
                    latencyMs = result.latencyMs,
                    ttftMs = result.ttftMs,
                    tokensPerSec = result.tokensPerSec,
                    tokensGenerated = result.tokensGenerated
                )
            } catch (e: Exception) {
                Timber.tag("InferenceManager").e(e, "Local inference failed")
                return InferenceResult(
                    text = "Error: ${e.message}",
                    backend = null,
                    computeUnit = null,
                    latencyMs = 0
                )
            }
        }
        // Model not loaded yet - return clear error
        return InferenceResult(
            text = "Model not loaded. Please download and load a model first.",
            backend = null,
            computeUnit = null,
            latencyMs = 0
        )
    }

    /**
     * Screen analysis using local GenieX VLM.
     */
    suspend fun analyzeScreen(screenBitmap: Bitmap): ScreenAnalysis {
        if (isInitialized && genieXEngine != null && genieXEngine!!.isVlmLoaded()) {
            val tempFile = saveBitmapToTempFile(screenBitmap)
            val result = genieXEngine!!.generateWithImage(tempFile.absolutePath, "Analyze this mobile screen. List all actionable elements (buttons, text fields, icons) with their approximate positions and suggested actions.")
            return ScreenAnalysis(
                description = result.text,
                actionableElements = extractActionableElements(result.text),
                backend = result.backend,
                computeUnit = result.computeUnit,
                latencyMs = result.latencyMs
            )
        }
        throw IllegalStateException("GenieX VLM not loaded")
    }

    private fun saveBitmapToTempFile(bitmap: Bitmap): java.io.File {
        val tempFile = java.io.File(context.cacheDir, "geniex_screen_${System.currentTimeMillis()}.jpg")
        bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, java.io.FileOutputStream(tempFile))
        return tempFile
    }

    private fun extractActionableElements(text: String): List<String> {
        return text.lines()
            .filter { it.contains("button") || it.contains("field") || it.contains("icon") || it.contains("tap") }
            .map { it.trim() }
    }

    fun getActiveBackend(): String? = genieXEngine?.getCurrentRuntimeId()
    fun getActiveComputeUnit(): String? = genieXEngine?.getCurrentComputeUnit()
    fun getActiveModelId(): String? = genieXEngine?.getCurrentModelId()
    fun isLocalAvailable(): Boolean = isInitialized && genieXEngine != null && genieXEngine!!.isModelLoaded()

    /**
     * Download and load a specific model.
     */
    suspend fun downloadAndLoadModel(
        modelName: String,
        precision: String,
        hub: com.geniex.sdk.bean.HubSource = com.geniex.sdk.bean.HubSource.AUTO,
        chipset: String? = null,
        displayName: String? = null,
        runtimeId: String = "llama_cpp",
        computeUnit: String = "npu",
        nGpuLayers: Int = 0,
        isVlm: Boolean = false
    ): Boolean {
        if (genieXEngine == null) return false

        val downloaded = genieXEngine!!.downloadModel(modelName, precision, hub, chipset, displayName)
        if (!downloaded) return false

        return genieXEngine!!.loadModel(modelName, runtimeId, computeUnit, nGpuLayers, isVlm)
    }

    fun shutdown() {
        modelScope.cancel()
        GenieXInferenceEngine.shutdown()
        isInitialized = false
    }

    data class InferenceResult(
        val text: String,
        val backend: String?,
        val computeUnit: String?,
        val latencyMs: Long,
        val ttftMs: Long = 0,
        val tokensPerSec: Double = 0.0,
        val tokensGenerated: Int = 0
    )

    data class ScreenAnalysis(
        val description: String,
        val actionableElements: List<String>,
        val backend: String?,
        val computeUnit: String?,
        val latencyMs: Long
    )
}