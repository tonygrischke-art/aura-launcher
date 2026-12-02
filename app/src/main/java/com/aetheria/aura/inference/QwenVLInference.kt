package com.aetheria.aura.inference

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.tensorflow.lite.Interpreter
import timber.log.Timber

/**
 * Qwen VL (Vision-Language) model wrapper.
 * Handles image preprocessing, text tokenization, and multimodal inference.
 * 
 * NOTE: The model file must be converted for Snapdragon (QNN-compatible TFLite).
 * MediaTek-compiled/AOT models will NOT work. See MODEL_CONVERSION.md for details.
 */
class QwenVLInference private constructor(
    private val engine: LocalInferenceEngine,
    private val tokenizer: QwenTokenizer,
    private val imageProcessor: QwenImageProcessor
) {

    companion object {
        private const val TAG = "QwenVLInference"
        private const val DEFAULT_MODEL_NAME = "qwen2-vl-2b-int4.tflite"
        private const val MAX_TOKENS = 2048
        private const val IMAGE_SIZE = 448

        @Volatile
        private var INSTANCE: QwenVLInference? = null

        /**
         * Initialize Qwen VL with model from assets or files directory.
         */
        suspend fun initialize(
            context: Context,
            modelFileName: String = DEFAULT_MODEL_NAME
        ): QwenVLInference {
            return withContext(Dispatchers.IO) {
                val modelPath = resolveModelPath(context, modelFileName)
                Timber.tag(TAG).i("Loading Qwen VL model from: $modelPath")

                val engine = LocalInferenceEngine.initialize(context, modelPath)
                val tokenizer = QwenTokenizer.loadFromAssets(context)
                val imageProcessor = QwenImageProcessor(IMAGE_SIZE)

                val instance = QwenVLInference(engine, tokenizer, imageProcessor)
                INSTANCE = instance
                Timber.tag(TAG).i("Qwen VL initialized with backend: ${engine.activeBackend.backendName}")
                instance
            }
        }

        private fun resolveModelPath(context: Context, fileName: String): String {
            // Check files dir first (for downloaded/updated models)
            val filesDir = context.filesDir.absolutePath
            val modelFile = java.io.File(filesDir, fileName)
            if (modelFile.exists()) {
                return modelFile.absolutePath
            }
            // Fallback to assets (bundled model)
            // Note: Assets need to be copied to files dir for TFLite to read
            val copiedPath = copyFromAssets(context, fileName)
            return copiedPath
        }

        private fun copyFromAssets(context: Context, fileName: String): String {
            val destFile = java.io.File(context.filesDir, fileName)
            if (destFile.exists()) return destFile.absolutePath

            context.assets.open(fileName).use { input ->
                destFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            return destFile.absolutePath
        }

        fun getInstance(): QwenVLInference? = INSTANCE

        fun shutdown() {
            INSTANCE = null
            LocalInferenceEngine.shutdown()
        }
    }

    /**
     * Run multimodal inference: image + text prompt → text response.
     * Returns the generated text and timing info.
     */
    data class InferenceResult(
        val text: String,
        val backend: LocalInferenceEngine.Backend,
        val latencyMs: Long,
        val tokensGenerated: Int
    )

    suspend fun generateResponse(
        image: Bitmap?,
        prompt: String,
        maxTokens: Int = MAX_TOKENS
    ): InferenceResult {
        val startTime = System.currentTimeMillis()

        return withContext(Dispatchers.IO) {
            // Preprocess image if provided
            val imageFeatures = image?.let { imageProcessor.preprocess(it) } ?: floatArrayOf()

            // Tokenize prompt
            val inputIds = tokenizer.encode(prompt)
            val attentionMask = IntArray(inputIds.size) { 1 }

            // TODO: Implement actual Qwen VL model inference
            // This requires the model's specific input/output format:
            // - input_ids: [1, seq_len] int32
            // - attention_mask: [1, seq_len] int32  
            // - pixel_values: [1, 3, H, W] float32 (if image provided)
            // - position_ids, etc.
            //
            // For now, return a placeholder indicating the model needs to be
            // properly converted and the inference loop implemented.

            val backend = engine.activeBackend
            val latencyMs = System.currentTimeMillis() - startTime

            InferenceResult(
                text = "[Qwen VL] Model inference not yet implemented. Backend: ${backend.backendName}, Latency: ${latencyMs}ms. " +
                       "Prompt: $prompt. Image: ${if (image != null) "provided" else "none"}. " +
                       "Input shape: ${engine.inputShape}, Output shape: ${engine.outputShape}",
                backend = backend,
                latencyMs = latencyMs,
                tokensGenerated = 0
            )
        }
    }

    /**
     * Screen-read capability: capture screen, analyze with Qwen VL, return structured result.
     */
    data class ScreenAnalysis(
        val description: String,
        val actionableElements: List<String>,
        val backend: LocalInferenceEngine.Backend,
        val latencyMs: Long
    )

    suspend fun analyzeScreen(screenBitmap: Bitmap): ScreenAnalysis {
        val startTime = System.currentTimeMillis()
        return withContext(Dispatchers.IO) {
            // TODO: Implement screen analysis with Qwen VL
            // Prompt: "Analyze this mobile screen. List all actionable elements (buttons, text fields, icons) 
            // with their approximate positions and suggested actions."
            val backend = engine.activeBackend
            val latencyMs = System.currentTimeMillis() - startTime
            ScreenAnalysis(
                description = "[Screen Analysis] Not yet implemented. Backend: ${backend.backendName}",
                actionableElements = emptyList(),
                backend = backend,
                latencyMs = latencyMs
            )
        }
    }

    fun getActiveBackend(): LocalInferenceEngine.Backend = engine.activeBackend
}

/**
 * Qwen tokenizer - handles BPE tokenization for Qwen models.
 * Loads vocab from assets.
 */
class QwenTokenizer private constructor(
    private val vocab: Map<String, Int>,
    private val merges: List<Pair<String, String>>,
    private val specialTokens: Map<String, Int>
) {
    companion object {
        fun loadFromAssets(context: Context): QwenTokenizer {
            // TODO: Load vocab.json and merges.txt from assets
            // For now, return a stub
            return QwenTokenizer(
                vocab = mapOf(),
                merges = emptyList(),
                specialTokens = mapOf(
                    "<|endoftext|>" to 151643,
                    "<|im_start|>" to 151644,
                    "<|im_end|>" to 151645
                )
            )
        }
    }

    fun encode(text: String): IntArray {
        // TODO: Implement BPE tokenization
        // For now, return dummy token IDs
        return text.split(" ").map { it.hashCode() and 0x7FFFFFFF }.toIntArray()
    }

    fun decode(tokens: IntArray): String {
        // TODO: Implement detokenization
        return tokens.joinToString(" ") { it.toString() }
    }
}

/**
 * Qwen image processor - resizes, normalizes, and patches images for vision encoder.
 */
class QwenImageProcessor(private val targetSize: Int) {
    fun preprocess(bitmap: Bitmap): FloatArray {
        // Resize to target size maintaining aspect ratio, then pad
        val resized = resizeAndPad(bitmap, targetSize, targetSize)

        // Convert to float [0,1] and normalize with ImageNet stats
        val pixels = IntArray(resized.width * resized.height)
        resized.getPixels(pixels, 0, resized.width, 0, 0, resized.width, resized.height)

        val floatPixels = FloatArray(3 * targetSize * targetSize)
        val mean = floatArrayOf(0.48145466f, 0.4578275f, 0.40821073f)
        val std = floatArrayOf(0.26862954f, 0.26130258f, 0.27577711f)

        for (y in 0 until targetSize) {
            for (x in 0 until targetSize) {
                val idx = y * targetSize + x
                val pixel = pixels[idx]
                val r = ((pixel shr 16) and 0xFF) / 255f
                val g = ((pixel shr 8) and 0xFF) / 255f
                val b = (pixel and 0xFF) / 255f

                floatPixels[0 * targetSize * targetSize + idx] = (r - mean[0]) / std[0]
                floatPixels[1 * targetSize * targetSize + idx] = (g - mean[1]) / std[1]
                floatPixels[2 * targetSize * targetSize + idx] = (b - mean[2]) / std[2]
            }
        }

        return floatPixels
    }

    private fun resizeAndPad(src: Bitmap, targetW: Int, targetH: Int): Bitmap {
        val scale = min(targetW.toFloat() / src.width, targetH.toFloat() / src.height)
        val newW = (src.width * scale).toInt()
        val newH = (src.height * scale).toInt()

        val scaled = Bitmap.createScaledBitmap(src, newW, newH, true)
        val result = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(result)
        canvas.drawColor(android.graphics.Color.BLACK)
        val left = (targetW - newW) / 2
        val top = (targetH - newH) / 2
        canvas.drawBitmap(scaled, left.toFloat(), top.toFloat(), null)
        return result
    }
}
