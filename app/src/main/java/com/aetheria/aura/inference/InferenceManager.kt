package com.aetheria.aura.inference

import android.app.Application
import android.content.Context
import com.aetheria.aura.actions.AuraAction
import com.aetheria.aura.net.HermesClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * Manages the local inference lifecycle and provides a unified interface
 * for both local Qwen VL and remote Hermes (NIM) fallback.
 */
class InferenceManager private constructor(
    private val context: Context
) {
    private val scope = CoroutineScope(Dispatchers.IO + Job())
    private var qwenVL: QwenVLInference? = null
    private var isInitialized = false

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
        scope.launch {
            try {
                Timber.tag("InferenceManager").i("Initializing local Qwen VL inference...")
                qwenVL = QwenVLInference.initialize(context)
                isInitialized = true
                Timber.tag("InferenceManager").i("Local inference ready with backend: ${qwenVL?.activeBackend.backendName}")
            } catch (e: Exception) {
                Timber.tag("InferenceManager").e(e, "Failed to initialize local inference, will use remote fallback")
                isInitialized = false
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

    /**
     * Generate response using local Qwen VL (primary) with Hermes fallback.
     */
    suspend fun generateResponse(
        prompt: String,
        image: android.graphics.Bitmap? = null
    ): InferenceResult {
        // Try local first
        if (isInitialized && qwenVL != null) {
            try {
                Timber.tag("InferenceManager").i("Running local inference...")
                val result = qwenVL!!.generateResponse(image, prompt)
                if (result.text.startsWith("[Qwen VL] Model inference not yet implemented")) {
                    throw UnsupportedOperationException("Local inference not fully implemented")
                }
                return InferenceResult(
                    text = result.text,
                    source = InferenceSource.LOCAL_QWEN_VL,
                    backend = result.backend,
                    latencyMs = result.latencyMs
                )
            } catch (e: Exception) {
                Timber.tag("InferenceManager").w(e, "Local inference failed, falling back to Hermes")
            }
        }

        // Fallback to remote Hermes
        return withContext(Dispatchers.IO) {
            val hermesResult = HermesClient.send(prompt)
            InferenceResult(
                text = when (hermesResult) {
                    is AuraAction.OpenApp -> "Opening ${hermesResult.target}"
                    else -> "Hermes: ${hermesResult}"
                },
                source = InferenceSource.REMOTE_HERMES,
                backend = null,
                latencyMs = 0
            )
        }
    }

    /**
     * Screen analysis using local Qwen VL.
     */
    suspend fun analyzeScreen(screenBitmap: android.graphics.Bitmap): QwenVLInference.ScreenAnalysis {
        if (isInitialized && qwenVL != null) {
            return qwenVL!!.analyzeScreen(screenBitmap)
        }
        throw IllegalStateException("Local inference not initialized")
    }

    fun getActiveBackend(): LocalInferenceEngine.Backend? = qwenVL?.getActiveBackend()

    fun isLocalAvailable(): Boolean = isInitialized && qwenVL != null

    fun shutdown() {
        scope.cancel()
        QwenVLInference.shutdown()
        isInitialized = false
    }

    enum class InferenceSource { LOCAL_QWEN_VL, REMOTE_HERMES }

    data class InferenceResult(
        val text: String,
        val source: InferenceSource,
        val backend: LocalInferenceEngine.Backend?,
        val latencyMs: Long
    )
}