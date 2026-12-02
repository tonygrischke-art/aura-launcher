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
            } catch (e: Exception) {
                Timber.tag("InferenceManager").e(e, "Failed to initialize GenieX inference: ${e.message}")
                isInitialized = false
                initError = e.message ?: "Unknown initialization error"
            }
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
        if (isInitialized && genieXEngine != null && genieXEngine!!.isModelLoaded()) {
            try {
                Timber.tag("InferenceManager").i("Running local GenieX inference...")
                val result = if (image != null && genieXEngine!!.isVlmLoaded()) {
                    val tempFile = saveBitmapToTempFile(image)
                    genieXEngine!!.generateWithImage(tempFile.absolutePath, prompt)
                } else {
                    genieXEngine!!.generateText(prompt)
                }
                if (!result.isError) {
                    return InferenceResult(
                        text = result.text,
                        backend = result.backend,
                        computeUnit = result.computeUnit,
                        latencyMs = result.latencyMs
                    )
                }
                Timber.tag("InferenceManager").w("Local inference error: ${result.text}")
                return InferenceResult(
                    text = result.text,
                    backend = result.backend,
                    computeUnit = result.computeUnit,
                    latencyMs = result.latencyMs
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
        val latencyMs: Long
    )

    data class ScreenAnalysis(
        val description: String,
        val actionableElements: List<String>,
        val backend: String?,
        val computeUnit: String?,
        val latencyMs: Long
    )
}