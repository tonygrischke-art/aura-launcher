package com.aetheria.aura

import android.util.Log
import com.aetheria.aura.actions.AuraAction
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.BenchmarkInfo
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.ExperimentalApi
import com.google.ai.edge.litertlm.benchmark

/** GenieXInferenceEngine – the core inference engine for Aura.
 *
 *  Two paths:
 *   - generateResponse(): NVIDIA NIM cloud path used by the agent loop (existing behavior).
 *   - initNpuBackend()/runNpuInference(): on-device NPU via LiteRT-LM (Qualcomm HTP / SM8850).
 *
 *  The NPU Engine and Conversation are created once and kept loaded.
 *  All NPU calls must happen off the main thread (Dispatchers.IO).
 *  No CPU, GPU or NIM fallback on the NPU path: every failure is logged with tag
 *  AURA_NPU and rethrown with the full stack trace.
 */
object GenieXInferenceEngine {

    const val NPU_TAG = "AURA_NPU"
    private const val TAG = "GenieXInferenceEngine"

    /** NPU model compiled for SM8850 (litert-community/Gemma3-1B-IT, q4, ekv1280). */
    const val NPU_MODEL_FILE_NAME = "Gemma3-1B-IT_q4_ekv1280_sm8850.litertlm"

    const val SYSTEM_PROMPT = """You are Aura, an on-device Android assistant.
Return EXACTLY one JSON object with no prose and no markdown fences:
{"action":"<action_name>","args":{"<key>":"<value>"}}
The action must be one of: open_app, open_url, call, send_sms, say, unknown.
If the command cannot be expressed as one of these, use {"action":"unknown","args":{}}."""

    private var npuEngine: Engine? = null
    private var npuConversation: Conversation? = null
    private val benchmarkStarted = java.util.concurrent.atomic.AtomicBoolean(false)

    @Volatile
    var lastNpuError: String? = null
        private set

    /** Generate a response via the NVIDIA NIM backend (agent-loop path). */
    @JvmStatic
    fun generateResponse(prompt: String): AuraAction {
        if (AuraPrefs.nimApiKey.isBlank()) {
            return AuraAction.Say("Add your NVIDIA API key in Aura Settings.")
        }
        val key = AuraPrefs.nimApiKey
        val model = AuraPrefs.nimModel
        val content = NvidiaNimClient.chat(SYSTEM_PROMPT, prompt, key, model)
        return AuraAction.parseFromModelText(content ?: "")
    }

    /** Load a model by its ModelInfo (llama.cpp path — not yet implemented). */
    @JvmStatic
    fun loadModel(info: ModelInfo): Boolean {
        Log.i(TAG, "Loading model: ${info.name} tier=${info.runtimeId} computeUnit=${info.computeUnit} isVlm=${info.isVlm}")
        return false
    }

    /** Unload the currently loaded model (llama.cpp path). */
    @JvmStatic
    fun unloadModel() {
        Log.i(TAG, "Unloading current model")
    }

    /** Returns the runtime ID string for the given compute unit. */
    @JvmStatic
    fun computeUnitToString(gpu: Boolean, vml: Boolean): String {
        if (vml) return "llama_cpp_vlm"
        return if (gpu) "llama_cpp_gpu" else "llama_cpp_cpu"
    }

    /** Initialize the NPU backend and keep the engine + conversation loaded.
     *  Idempotent: reuses a live conversation if one exists.
     *  Must be called off the main thread.
     *  @return init time in milliseconds (0 when reusing an existing engine).
     *  @throws Throwable on any failure; full trace logged to AURA_NPU.
     */
    @JvmStatic
    @Synchronized
    fun initNpuBackend(nativeLibDir: String, modelAbsolutePath: String): Long {
        npuConversation?.let { existing ->
            if (existing.isAlive) {
                Log.i(NPU_TAG, "initNpuBackend: reusing live conversation")
                return 0L
            }
        }

        try {
            Log.i(NPU_TAG, "initNpuBackend: nativeLibDir=$nativeLibDir")
            Log.i(NPU_TAG, "initNpuBackend: modelPath=$modelAbsolutePath")
            val modelFile = java.io.File(modelAbsolutePath)
            require(modelFile.exists() && modelFile.canRead()) {
                "Model not readable: $modelAbsolutePath (exists=${modelFile.exists()})"
            }
            Log.i(NPU_TAG, "initNpuBackend: modelSize=${modelFile.length()}")

            // Text-only Gemma3-1B model: NPU backend only, no vision/audio backends.
            val config = EngineConfig(
                modelPath = modelAbsolutePath,
                backend = Backend.NPU(nativeLibraryDir = nativeLibDir)
            )

            val startNs = System.nanoTime()
            val e = Engine(config)
            if (!e.isInitialized()) {
                e.initialize()
            }
            val initMs = (System.nanoTime() - startNs) / 1_000_000
            Log.i(NPU_TAG, "Engine initialized in $initMs ms (isInitialized=${e.isInitialized()})")

            val conv = e.createConversation(
                ConversationConfig(systemInstruction = Contents.of(SYSTEM_PROMPT))
            )
            Log.i(NPU_TAG, "Conversation created (alive=${conv.isAlive})")

            npuEngine = e
            npuConversation = conv
            lastNpuError = null
            return initMs
        } catch (t: Throwable) {
            lastNpuError = Log.getStackTraceString(t)
            Log.e(NPU_TAG, "initNpuBackend FAILED", t)
            closeNpuLocked()
            throw t
        }
    }

    /** Run inference on the NPU engine (initializes lazily if needed).
     *  Must be called off the main thread.
     *  @return the raw model reply text.
     *  @throws Throwable on any failure; full trace logged to AURA_NPU.
     */
    @OptIn(ExperimentalApi::class)
    @JvmStatic
    @Synchronized
    fun runNpuInference(nativeLibDir: String, modelAbsolutePath: String, prompt: String): String {
        try {
            if (npuConversation == null) {
                initNpuBackend(nativeLibDir, modelAbsolutePath)
            }
            val conv = npuConversation ?: error("Conversation unavailable after init")

            val startNs = System.nanoTime()
            val message = conv.sendMessage(prompt)
            val wallMs = (System.nanoTime() - startNs) / 1_000_000

            // Extract the reply BEFORE asking for benchmark info: the SDK only enables
            // benchmark metrics on engines created with BenchmarkParams, and that call
            // throws otherwise. A missing metric must never discard a real reply.
            val reply = extractText(message.contents)
            Log.i(NPU_TAG, "Reply: $reply")
            Log.i(NPU_TAG, "sendMessage done in $wallMs ms")

            val bench = try {
                conv.getBenchmarkInfo()
            } catch (t: Throwable) {
                Log.w(NPU_TAG, "conversation benchmark info unavailable: ${t.message}")
                null
            }
            if (bench != null) {
                logBench(bench)
            }

            lastNpuError = null
            maybeRunBenchmarkAsync(nativeLibDir, modelAbsolutePath)
            return reply
        } catch (t: Throwable) {
            lastNpuError = Log.getStackTraceString(t)
            Log.e(NPU_TAG, "runNpuInference FAILED", t)
            throw t
        }
    }

    /** Extract the plain-text parts of a LiteRT-LM reply. */
    @JvmStatic
    private fun extractText(contents: Contents): String =
        contents.contents.mapNotNull { c ->
            when (c) {
                is Content.Text -> c.text
                else -> null
            }
        }.joinToString("\n")
            .ifBlank { contents.toString() }

    private fun logBench(b: BenchmarkInfo) {
        Log.i(
            NPU_TAG,
            "bench init=${b.initTimeInSecond}s " +
                "ttft=${b.timeToFirstTokenInSecond}s " +
                "prefill=${b.lastPrefillTokenCount}tok@${b.lastPrefillTokensPerSecond}tok/s " +
                "decode=${b.lastDecodeTokenCount}tok@${b.lastDecodeTokensPerSecond}tok/s"
        )
    }

    /**
     * The SDK only reports benchmark metrics on engines created with BenchmarkParams,
     * which happens inside the SDK's own benchmark() helper (nativeCreateBenchmark).
     * Run it once in the background on the NPU backend so we get real init / TTFT /
     * prefill / decode numbers without touching the live conversation.
     */
    @OptIn(ExperimentalApi::class)
    private fun maybeRunBenchmarkAsync(nativeLibDir: String, modelAbsolutePath: String) {
        if (!benchmarkStarted.compareAndSet(false, true)) return
        Thread {
            try {
                Log.i(NPU_TAG, "benchmark: starting SDK benchmark on NPU backend")
                val info = benchmark(
                    modelPath = modelAbsolutePath,
                    backend = Backend.NPU(nativeLibraryDir = nativeLibDir),
                    prefillTokens = 128,
                    decodeTokens = 32,
                    cacheDir = null,
                    prompt = "hi"
                )
                logBench(info)
            } catch (t: Throwable) {
                Log.e(NPU_TAG, "benchmark FAILED", t)
            }
        }.apply { name = "aura-npu-benchmark" }.start()
    }

    /** Close the NPU engine and conversation. Safe to call multiple times. */
    @JvmStatic
    @Synchronized
    fun closeNpu() {
        closeNpuLocked()
    }

    private fun closeNpuLocked() {
        try {
            npuConversation?.close()
        } catch (t: Throwable) {
            Log.w(NPU_TAG, "conversation close failed", t)
        }
        try {
            npuEngine?.close()
        } catch (t: Throwable) {
            Log.w(NPU_TAG, "engine close failed", t)
        }
        npuConversation = null
        npuEngine = null
    }
}

/** Model information container used by the inference engine. */
data class ModelInfo(
    val name: String,
    val runtimeId: String,
    val computeUnit: String,
    val isVlm: Boolean,
    val heretic: Boolean,
    val quantization: String,
    val mmproj: Boolean
)
