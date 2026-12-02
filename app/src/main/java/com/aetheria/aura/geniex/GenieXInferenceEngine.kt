package com.aetheria.aura.geniex

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import com.geniex.sdk.GenieXSdk
import com.geniex.sdk.LlmWrapper
import com.geniex.sdk.ModelManagerWrapper
import com.geniex.sdk.VlmWrapper
import com.geniex.sdk.bean.ComputeUnitValue
import com.geniex.sdk.bean.GenerationConfig
import com.geniex.sdk.bean.HubSource
import com.geniex.sdk.bean.LlmCreateInput
import com.geniex.sdk.bean.LlmStreamResult
import com.geniex.sdk.bean.ModelConfig
import com.geniex.sdk.bean.ModelPaths
import com.geniex.sdk.bean.ModelPullInput
import com.geniex.sdk.bean.ModelPullProgress
import com.geniex.sdk.bean.VlmChatMessage
import com.geniex.sdk.bean.VlmContent
import com.geniex.sdk.bean.VlmCreateInput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.text.Charsets
import timber.log.Timber

/**
 * GenieX inference engine wrapper.
 * Handles model download, loading, and inference for both LLM and VLM.
 * Supports NPU (QAIRT), GPU, and CPU backends via llama.cpp and Qualcomm AI Engine Direct.
 */
class GenieXInferenceEngine private constructor(
    private val context: Context,
    private val modelScope: CoroutineScope,
    private val onBackendSelected: (String) -> Unit
) {

    companion object {
        private const val TAG = "GenieXInferenceEngine"

        @Volatile
        private var INSTANCE: GenieXInferenceEngine? = null

        /**
         * Initialize GenieX SDK and create the inference engine.
         */
        fun initialize(
            context: Context,
            modelScope: CoroutineScope,
            onBackendSelected: (String) -> Unit = { _ -> }
        ): GenieXInferenceEngine {
            return synchronized(this) {
                INSTANCE ?: GenieXInferenceEngine(context, modelScope, onBackendSelected).also {
                    INSTANCE = it
                }
            }
        }

        fun getInstance(): GenieXInferenceEngine? = INSTANCE

        fun shutdown() {
            INSTANCE = null
        }
    }

    init {
        // Initialize GenieX SDK
        GenieXSdk.getInstance().init(context, object : GenieXSdk.InitCallback {
            override fun onSuccess() {
                Timber.tag(TAG).i("GenieX SDK initialized successfully")
            }

            override fun onFailure(reason: String) {
                Timber.tag(TAG).e("GenieX SDK init failed: $reason")
            }
        })
    }

    /** Currently loaded LLM wrapper. */
    private var llmWrapper: LlmWrapper? = null

    /** Currently loaded VLM wrapper. */
    private var vlmWrapper: VlmWrapper? = null

    /** Current model ID. */
    private var currentModelId: String? = null

    /** Current model type ("chat"/"llm" or "vlm"/"multimodal"). */
    private var currentModelType: String? = null

    /** Current runtime ID ("llama_cpp" or "qairt"). */
    private var currentRuntimeId: String? = null

    /** Current compute unit. */
    private var currentComputeUnit: String? = null

    /** VLM vision config (image size, patch size, etc.). */
    private var vlmVisionConfig: VlmVisionConfig? = null

    /**
     * Download a model from the specified hub.
     */
    suspend fun downloadModel(
        modelName: String,
        precision: String,
        hub: HubSource = HubSource.AUTO,
        chipset: String? = null,
        displayName: String? = null
    ): Boolean {
        return withContext(Dispatchers.IO) {
            val input = ModelPullInput(
                model_name = modelName,
                precision = precision,
                hub = hub,
                chipset = chipset,
                display_name = displayName
            )

            val result = ModelManagerWrapper.pullFlow(input)
            var success = false
            result.collect { progress ->
                when (progress) {
                    is ModelPullProgress.Completed -> {
                        Timber.tag(TAG).i("Model downloaded: ${progress.modelName}")
                        success = true
                    }
                    is ModelPullProgress.Progress -> {
                        Timber.tag(TAG).d("Download progress: ${progress.fraction * 100}%")
                    }
                    is ModelPullProgress.Error -> {
                        Timber.tag(TAG).e(progress.throwable, "Download failed")
                    }
                    else -> Timber.tag(TAG).d("Unhandled progress type: ${progress::class.simpleName}")
                }
            }
            success
        }
    }

    /**
     * Load a downloaded model.
     * @param modelName The model name (same as used in download)
     * @param runtimeId "llama_cpp" or "qairt"
     * @param computeUnit Compute unit: "npu", "gpu", "cpu", or "HTP0" (QAIRT)
     * @param nGpuLayers Number of GPU layers for llama.cpp GPU mode
     * @param isVlm Whether this is a vision-language model
     */
    suspend fun loadModel(
        modelName: String,
        runtimeId: String,
        computeUnit: String,
        nGpuLayers: Int = 0,
        isVlm: Boolean = false
    ): Boolean {
        return withContext(Dispatchers.IO) {
            // Get model paths from the manager
            val paths: ModelPaths? = ModelManagerWrapper.getPaths(modelName)
            if (paths == null) {
                Timber.tag(TAG).e("Model paths not found for $modelName — download it first")
                return@withContext false
            }

            // Use manifest runtime_id if available, otherwise use provided one
            val resolvedRuntimeId = paths.runtime_id.ifEmpty { runtimeId }

            val isQairt = resolvedRuntimeId == "qairt"

            // Configure model config based on runtime
            val config = if (isQairt) {
                // QAIRT requires nCtx=0 and nGpuLayers=0 (fixed at compile time)
                ModelConfig(nCtx = 0, nGpuLayers = 0)
            } else {
                ModelConfig(
                    nCtx = if (isVlm) vlmContextSize(vlmVisionConfig) else 4096,
                    nGpuLayers = nGpuLayers,
                    nBatch = if (isVlm) 2048 else null,
                    nUBatch = if (isVlm) 512 else null,
                    nThreads = if (isVlm) 4 else null
                )
            }

            if (isVlm) {
                // Load VLM
                vlmVisionConfig = paths.mmproj_path?.takeIf { it.isNotEmpty() }?.let { GgufVisionReader.read(java.io.File(it)) }
                vlmVisionConfig?.let {
                    Timber.tag(TAG).d("vision tower: ${it.imageSize}px, patch ${it.patchSize}, merge ${it.spatialMergeSize} -> ${it.tokenCount} image tokens")
                } ?: Timber.tag(TAG).w("no vision config from mmproj; preprocessing at 448")

                vlmWrapper = VlmWrapper
                    .builder()
                    .vlmCreateInput(
                        VlmCreateInput(
                            model_path = paths.model_path,
                            mmproj_path = paths.mmproj_path,
                            config = config,
                            runtime_id = resolvedRuntimeId,
                            compute_unit = computeUnit
                        )
                    )
                    .build()
                    .getOrThrow()

                currentModelType = "vlm"
                Timber.tag(TAG).i("VLM loaded with runtime: $resolvedRuntimeId, compute unit: $computeUnit")
            } else {
                // Load LLM
                llmWrapper = LlmWrapper
                    .builder()
                    .llmCreateInput(
                        LlmCreateInput(
                            model_path = paths.model_path,
                            tokenizer_path = paths.tokenizer_path,
                            config = config,
                            runtime_id = resolvedRuntimeId,
                            compute_unit = computeUnit
                        )
                    )
                    .build()
                    .getOrThrow()

                currentModelType = "llm"
                Timber.tag(TAG).i("LLM loaded with runtime: $resolvedRuntimeId, compute unit: $computeUnit")
            }

            currentModelId = modelName
            currentRuntimeId = resolvedRuntimeId
            currentComputeUnit = computeUnit

            // Report active backend
            val backendLabel = when {
                isQairt -> "NPU_QAIRT"
                computeUnit == "npu" || computeUnit == "HTP0" -> "NPU_llama_cpp"
                computeUnit == "gpu" -> "GPU_llama_cpp"
                computeUnit == "cpu" -> "CPU_llama_cpp"
                else -> "UNKNOWN"
            }
            onBackendSelected(backendLabel)

            true
        }
    }

    /**
     * Generate text response from a prompt (LLM only).
     */
    suspend fun generateText(
        prompt: String,
        maxTokens: Int = 2048,
        enableThinking: Boolean = false
    ): GenieXResult {
        if (llmWrapper == null) {
            return GenieXResult.error("No LLM loaded")
        }

        return withContext(Dispatchers.IO) {
            val sb = StringBuilder()
            var firstTokenTime: Long? = null
            val startTime = System.currentTimeMillis()
            var resultText: GenieXResult? = null

            llmWrapper!!
                .applyChatTemplate(
                    arrayOf(com.geniex.sdk.bean.ChatMessage("user", prompt)),
                    null, // tools
                    enableThinking
                )
                .onSuccess { templateOutput ->
                    val config = GenerationConfig(maxTokens = maxTokens)
                    llmWrapper!!
                        .generateStreamFlow(templateOutput.formattedText, config)
                        .collect { result ->
                            when (result) {
                                is LlmStreamResult.Token -> {
                                    if (firstTokenTime == null) {
                                        firstTokenTime = System.currentTimeMillis()
                                    }
                                    sb.append(result.text)
                                }
                                is LlmStreamResult.Completed -> {
                                    val latencyMs = System.currentTimeMillis() - startTime
                                    val ttftMs = firstTokenTime?.let { it - startTime } ?: 0L
                                    val tokensPerSec = if (latencyMs > 0) {
                                        (result.profile.generatedTokens * 1000.0 / latencyMs)
                                    } else 0.0
                                    resultText = GenieXResult(
                                        text = sb.toString(),
                                        backend = currentRuntimeId!!,
                                        computeUnit = currentComputeUnit!!,
                                        latencyMs = latencyMs,
                                        ttftMs = ttftMs,
                                        tokensPerSec = tokensPerSec,
                                        tokensGenerated = result.profile.generatedTokens
                                    )
                                }
                                is LlmStreamResult.Error -> {
                                    resultText = GenieXResult.error(result.throwable.message ?: "Generation error")
                                }
                            }
                        }
                }
                .onFailure { error ->
                    resultText = GenieXResult.error(error.message)
                }

            resultText ?: GenieXResult.error("Unexpected flow completion")
        }
    }

    /**
     * Generate response from image + text prompt (VLM only).
     */
    suspend fun generateWithImage(
        imagePath: String,
        prompt: String,
        maxTokens: Int = 2048,
        enableThinking: Boolean = false
    ): GenieXResult {
        if (vlmWrapper == null) {
            return GenieXResult.error("No VLM loaded")
        }

        return withContext(Dispatchers.IO) {
            val sb = StringBuilder()
            var firstTokenTime: Long? = null
            val startTime = System.currentTimeMillis()
            var resultText: GenieXResult? = null

            val contents = mutableListOf<VlmContent>()
            contents.add(VlmContent("image", imagePath))
            contents.add(VlmContent("text", prompt))

            val message = VlmChatMessage(role = "user", contents = contents)

            vlmWrapper!!
                .applyChatTemplate(arrayOf(message), null, enableThinking)
                .onSuccess { templateOutput ->
                    val baseConfig = GenerationConfig(maxTokens = maxTokens)
                    val configWithMedia = vlmWrapper!!.injectMediaPathsToConfig(
                        arrayOf(message),
                        baseConfig
                    )

                    vlmWrapper!!
                        .generateStreamFlow(templateOutput.formattedText, configWithMedia)
                        .collect { result ->
                            when (result) {
                                is LlmStreamResult.Token -> {
                                    if (firstTokenTime == null) {
                                        firstTokenTime = System.currentTimeMillis()
                                    }
                                    sb.append(result.text)
                                }
                                is LlmStreamResult.Completed -> {
                                    val latencyMs = System.currentTimeMillis() - startTime
                                    val ttftMs = firstTokenTime?.let { it - startTime } ?: 0L
                                    val tokensPerSec = if (latencyMs > 0) {
                                        (result.profile.generatedTokens * 1000.0 / latencyMs)
                                    } else 0.0
                                    resultText = GenieXResult(
                                        text = sb.toString(),
                                        backend = currentRuntimeId!!,
                                        computeUnit = currentComputeUnit!!,
                                        latencyMs = latencyMs,
                                        ttftMs = ttftMs,
                                        tokensPerSec = tokensPerSec,
                                        tokensGenerated = result.profile.generatedTokens
                                    )
                                }
                                is LlmStreamResult.Error -> {
                                    resultText = GenieXResult.error(result.throwable.message ?: "Generation error")
                                }
                            }
                        }
                }
                .onFailure { error ->
                    resultText = GenieXResult.error(error.message)
                }

            resultText ?: GenieXResult.error("Unexpected flow completion")
        }
    }

    /**
     * Check if a model is downloaded and available.
     */
    suspend fun isModelAvailable(modelName: String): Boolean {
        return withContext(Dispatchers.IO) {
            ModelManagerWrapper.getPaths(modelName) != null
        }
    }

    /**
     * Unload current model.
     */
    suspend fun unloadModel() {
        withContext(Dispatchers.IO) {
            if (vlmWrapper != null) {
                vlmWrapper!!.stopStream()
                vlmWrapper!!.destroy()
                vlmWrapper = null
            }
            if (llmWrapper != null) {
                llmWrapper!!.stopStream()
                llmWrapper!!.destroy()
                llmWrapper = null
            }
            currentModelId = null
            currentModelType = null
            currentRuntimeId = null
            currentComputeUnit = null
            vlmVisionConfig = null
            Timber.tag(TAG).i("Model unloaded")
        }
    }

    fun isModelLoaded(): Boolean = llmWrapper != null || vlmWrapper != null
    fun getCurrentModelId(): String? = currentModelId
    fun getCurrentRuntimeId(): String? = currentRuntimeId
    fun getCurrentComputeUnit(): String? = currentComputeUnit
    fun isVlmLoaded(): Boolean = vlmWrapper != null

    /**
     * Calculate VLM context size based on vision config.
     */
    private fun vlmContextSize(vision: VlmVisionConfig?): Int {
        val needed = (vision?.tokenCount ?: 0) + 2048
        var ctx = 4096
        while (ctx < needed) ctx *= 2
        return ctx
    }

    /**
     * Result of a GenieX inference.
     */
    data class GenieXResult(
        val text: String,
        val backend: String = "",
        val computeUnit: String = "",
        val latencyMs: Long = 0,
        val ttftMs: Long = 0,
        val tokensPerSec: Double = 0.0,
        val tokensGenerated: Int = 0,
        val isError: Boolean = false
    ) {
        companion object {
            fun error(message: String): GenieXResult = GenieXResult(
                text = "Error: $message",
                isError = true
            )
        }
    }
}

/**
 * Vision config read from mmproj GGUF.
 */
class VlmVisionConfig(
    val imageSize: Int,
    val patchSize: Int,
    val spatialMergeSize: Int,
    val tokenCount: Int
)

/**
 * Reads vision config from mmproj GGUF file.
 * Mirrors the logic from the GenieX demo app's GgufVisionReader.
 */
class GgufVisionReader {
    companion object {
        fun read(file: java.io.File): VlmVisionConfig? {
            try {
                val raf = java.io.RandomAccessFile(file, "r")
                val magic = raf.readInt()
                if (magic != 0x67677566) { // "gguf" in little-endian
                    raf.close()
                    return null
                }

                val version = raf.readInt()
                val tensorCount = raf.readLong()
                val metadataKvCount = raf.readLong()

                // Skip tensor infos
                for (i in 0 until tensorCount) {
                    val nameLen = raf.readLong()
                    raf.seek(raf.filePointer + nameLen)
                    raf.readInt() // ggml_type
                    val nDims = raf.readInt()
                    for (d in 0 until nDims) {
                        raf.readLong() // dim
                    }
                    val offset = raf.readLong()
                    raf.seek(raf.filePointer + 8) // skip offset
                }

                // Read metadata
                var imageSize = 0
                var patchSize = 0
                var spatialMergeSize = 0
                var tokenCount = 0

                for (i in 0 until metadataKvCount) {
                    val keyLen = raf.readLong()
                    val keyBytes = ByteArray(keyLen.toInt())
                    raf.readFully(keyBytes)
                    val key = String(keyBytes, kotlin.text.Charsets.UTF_8)

                    val valueType = raf.readInt()
                    when (key) {
                        "mmproj.image_size" -> {
                            if (valueType == 6) { // uint32
                                imageSize = raf.readInt()
                            }
                        }
                        "mmproj.patch_size" -> {
                            if (valueType == 6) {
                                patchSize = raf.readInt()
                            }
                        }
                        "mmproj.spatial_merge_size" -> {
                            if (valueType == 6) {
                                spatialMergeSize = raf.readInt()
                            }
                        }
                        else -> {
                            // Skip other values
                            when (valueType) {
                                0, 1, 2, 3, 4, 5 -> raf.readLong() // int8-64
                                6, 7 -> raf.readLong() // uint8-64
                                8, 9 -> raf.readDouble() // float32/64
                                10 -> { // bool
                                    raf.readByte()
                                }
                                11 -> { // string
                                    val len = raf.readLong()
                                    raf.seek(raf.filePointer + len)
                                }
                                12 -> { // array
                                    val arrType = raf.readInt()
                                    val arrLen = raf.readLong()
                                    // Skip array elements
                                    when (arrType) {
                                        0, 1, 2, 3, 4, 5, 6, 7 -> raf.seek(raf.filePointer + arrLen * 8)
                                        8, 9 -> raf.seek(raf.filePointer + arrLen * 8)
                                        10 -> raf.seek(raf.filePointer + arrLen)
                                        11 -> {
                                            repeat(arrLen.toInt()) {
                                                val len = raf.readLong()
                                                raf.seek(raf.filePointer + len)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                raf.close()

                if (imageSize > 0 && patchSize > 0 && spatialMergeSize > 0) {
                    tokenCount = (imageSize / patchSize) * (imageSize / patchSize) / (spatialMergeSize * spatialMergeSize)
                    return VlmVisionConfig(imageSize, patchSize, spatialMergeSize, tokenCount)
                }
            } catch (e: Exception) {
                Timber.tag("GgufVisionReader").w(e, "Failed to read vision config")
            }
            return null
        }
    }
}