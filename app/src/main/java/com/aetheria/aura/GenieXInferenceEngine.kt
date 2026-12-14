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
import com.google.ai.edge.litertlm.ExperimentalFlags

/** GenieXInferenceEngine – the core inference engine for Aura.
 *
 *  Two paths:
 *   - generateResponse(): NVIDIA NIM cloud path used by the agent loop (existing behavior).
 *   - initNpuBackend()/runNpuInference(): on-device NPU via LiteRT-LM (Qualcomm HTP / SM8850).
 *
 *  The NPU Engine is created once and kept loaded across messages. Two conversations
 *  share that one engine:
 *   - the action conversation: answers with one JSON action object,
 *   - the chat conversation: answers with plain conversational text.
 *  A message that does not resolve to an action is answered by the chat conversation.
 *
 *  All NPU calls must happen off the main thread (Dispatchers.IO).
 *  No CPU, GPU or NIM fallback on the NPU path: every failure is logged with tag
 *  AURA_NPU and rethrown with the full stack trace.
 */
object GenieXInferenceEngine {

    const val NPU_TAG = "AURA_NPU"
    private const val TAG = "GenieXInferenceEngine"

    /** The model's KV cache holds 1280 tokens; recycle a conversation before it overflows. */
    private const val CONTEXT_TOKEN_LIMIT = 1000

    /** NPU model compiled for SM8850 (litert-community/Gemma3-1B-IT, q4, ekv1280). */
    const val NPU_MODEL_FILE_NAME = "Gemma3-1B-IT_q4_ekv1280_sm8850.litertlm"

    const val SYSTEM_PROMPT = """You are Aura, an on-device Android assistant.
Return EXACTLY one JSON object with no prose and no markdown fences:
{"action":"<action_name>","args":{"<key>":"<value>"}}
The action must be one of: open_app, open_url, call, send_sms, say, unknown.
If the command cannot be expressed as one of these, use {"action":"unknown","args":{}}."""

    /** Action contract: the model answers with one JSON action object. */
    const val ACTION_SYSTEM_PROMPT = """You are Aura, an on-device Android assistant.
You turn a user message into ONE JSON action object.
Reply with EXACTLY one JSON object, no prose, no markdown fences.
Allowed actions:
{"action":"open_app","args":{"target":"<app name>"}}
{"action":"open_url","args":{"url":"<url>"}}
{"action":"call","args":{"phone":"<name or number>"}}
{"action":"send_sms","args":{"phone":"<name or number>","message":"<text>"}}
{"action":"say","args":{"text":"<reply>"}}
{"action":"unknown","args":{}}
Use {"action":"unknown","args":{}} when the message is plain conversation, a question, or anything you cannot execute as an action.
Examples:
User: open YouTube -> {"action":"open_app","args":{"target":"YouTube"}}
User: what is the capital of France -> {"action":"unknown","args":{}}
"""

    /** Chat contract: the model answers with plain conversational text. */
    const val CHAT_SYSTEM_PROMPT = """You are Aura, a friendly on-device Android assistant.
Answer the user directly with plain conversational text.
Keep it short (one or two sentences). No JSON, no markdown fences, no lists.
"""

    private var npuEngine: Engine? = null
    private var npuConversation: Conversation? = null
    private var npuChatConversation: Conversation? = null

    @Volatile
    var lastNpuError: String? = null
        private set

    /** Backend + timing line for the last successful NPU reply. */
    @Volatile
    var lastNpuStats: String? = null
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
    @OptIn(ExperimentalApi::class)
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

            // BenchmarkParams must be set BEFORE the Engine is constructed: the SDK reads
            // ExperimentalFlags.enableBenchmark inside the Engine constructor and passes
            // it to nativeCreateEngine. Without it, Conversation.getBenchmarkInfo() throws
            // "Benchmark is not enabled. Please make sure the BenchmarkParams is set in
            // the EngineSettings." and the run fails after the reply was produced.
            ExperimentalFlags.enableBenchmark = true
            Log.i(NPU_TAG, "ExperimentalFlags.enableBenchmark=${ExperimentalFlags.enableBenchmark}")

            val startNs = System.nanoTime()
            val e = Engine(config)
            if (!e.isInitialized()) {
                e.initialize()
            }
            val initMs = (System.nanoTime() - startNs) / 1_000_000
            Log.i(NPU_TAG, "Engine initialized in $initMs ms (isInitialized=${e.isInitialized()})")

            val conv = e.createConversation(
                ConversationConfig(systemInstruction = Contents.of(ACTION_SYSTEM_PROMPT))
            )
            Log.i(NPU_TAG, "Action conversation created (alive=${conv.isAlive})")

            val chatConv = e.createConversation(
                ConversationConfig(systemInstruction = Contents.of(CHAT_SYSTEM_PROMPT))
            )
            Log.i(NPU_TAG, "Chat conversation created (alive=${chatConv.isAlive})")

            npuEngine = e
            npuConversation = conv
            npuChatConversation = chatConv
            lastNpuError = null
            return initMs
        } catch (t: Throwable) {
            lastNpuError = Log.getStackTraceString(t)
            Log.e(NPU_TAG, "initNpuBackend FAILED", t)
            closeNpuLocked()
            throw t
        }
    }

    /** Result of one NPU turn: either an action to run, or a plain text answer. */
    sealed class NpuResult {
        /** The model produced an action Aura should execute (JSON is not shown). */
        data class Action(val action: AuraAction) : NpuResult()

        /** Plain conversation: the model answered with text. */
        data class Chat(val text: String) : NpuResult()
    }

    /**
     * Run one turn on the NPU engine (initializes lazily if needed).
     *
     * The action conversation answers first. If it returns a usable action, that is the
     * result. If it returns "unknown", the message was plain conversation, so the chat
     * conversation answers it with plain text.
     *
     * Must be called off the main thread.
     * @throws Throwable on any failure; full trace logged to AURA_NPU.
     */
    @OptIn(ExperimentalApi::class)
    @JvmStatic
    @Synchronized
    fun runNpuTurn(nativeLibDir: String, modelAbsolutePath: String, prompt: String): NpuResult {
        try {
            if (npuConversation == null) {
                initNpuBackend(nativeLibDir, modelAbsolutePath)
            }
            val conv = npuConversation ?: error("Conversation unavailable after init")

            // The model has a 1280-token KV cache (ekv1280). Once a conversation's
            // history gets close to that, recycle the conversation (the Engine stays
            // loaded, so no model reload).
            if (conv.getTokenCount() > CONTEXT_TOKEN_LIMIT) {
                Log.i(NPU_TAG, "action conversation at ${conv.getTokenCount()} tokens, recycling")
                recycleActionConversation()
            }
            val conv2 = npuConversation ?: error("Conversation unavailable after recycle")

            val startNs = System.nanoTime()
            val message = conv2.sendMessage(prompt)
            val wallMs = (System.nanoTime() - startNs) / 1_000_000

            // Extract the reply BEFORE asking for benchmark info: a stats failure must
            // never hide a real reply.
            val reply = extractText(message.contents)
            Log.i(NPU_TAG, "Reply: $reply")
            Log.i(NPU_TAG, "sendMessage done in $wallMs ms")

            val bench = try {
                conv2.getBenchmarkInfo()
            } catch (t: Throwable) {
                Log.w(NPU_TAG, "conversation benchmark info unavailable: ${t.message}")
                null
            }
            lastNpuStats = buildStats(bench, wallMs)
            Log.i(NPU_TAG, "stats: $lastNpuStats")

            val action = AuraAction.parseFromModelText(reply)
            if (action != AuraAction.Unknown) {
                Log.i(NPU_TAG, "action: $action")
                lastNpuError = null
                return NpuResult.Action(action)
            }

            // "unknown" means plain conversation: ask the chat conversation instead.
            Log.i(NPU_TAG, "action=unknown, falling back to chat conversation")
            val chatConv = npuChatConversation ?: error("Chat conversation unavailable after init")
            if (chatConv.getTokenCount() > CONTEXT_TOKEN_LIMIT) {
                Log.i(NPU_TAG, "chat conversation at ${chatConv.getTokenCount()} tokens, recycling")
                recycleChatConversation()
            }
            val chatConv2 = npuChatConversation ?: error("Chat conversation unavailable after recycle")
            val chatStartNs = System.nanoTime()
            val chatMessage = chatConv2.sendMessage(prompt)
            val chatWallMs = (System.nanoTime() - chatStartNs) / 1_000_000
            val chatText = extractText(chatMessage.contents)
            Log.i(NPU_TAG, "Chat reply: $chatText")
            Log.i(NPU_TAG, "chat sendMessage done in $chatWallMs ms")
            lastNpuError = null
            return NpuResult.Chat(chatText)
        } catch (t: Throwable) {
            lastNpuError = Log.getStackTraceString(t)
            Log.e(NPU_TAG, "runNpuTurn FAILED", t)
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

    /** Recycle the action conversation, keeping the Engine loaded. */
    private fun recycleActionConversation() {
        val e = npuEngine ?: return
        try {
            npuConversation?.close()
        } catch (t: Throwable) {
            Log.w(NPU_TAG, "action conversation close failed", t)
        }
        npuConversation = e.createConversation(
            ConversationConfig(systemInstruction = Contents.of(ACTION_SYSTEM_PROMPT))
        )
        Log.i(NPU_TAG, "Action conversation recycled (engine still loaded)")
    }

    /** Recycle the chat conversation, keeping the Engine loaded. */
    private fun recycleChatConversation() {
        val e = npuEngine ?: return
        try {
            npuChatConversation?.close()
        } catch (t: Throwable) {
            Log.w(NPU_TAG, "chat conversation close failed", t)
        }
        npuChatConversation = e.createConversation(
            ConversationConfig(systemInstruction = Contents.of(CHAT_SYSTEM_PROMPT))
        )
        Log.i(NPU_TAG, "Chat conversation recycled (engine still loaded)")
    }

    /**
     * Human-readable backend + timing line shown under the reply in chat.
     * Uses the SDK benchmark metrics when they are available; a missing metric
     * degrades the line, it never fails the reply.
     * All numbers are rounded to one decimal.
     */
    private fun buildStats(bench: BenchmarkInfo?, wallMs: Long): String {
        val sb = StringBuilder()
        sb.append("NPU (QNN/HTP)")
        if (bench != null) {
            sb.append(" · init ").append(round1(bench.initTimeInSecond)).append("s")
            sb.append(" · ttft ").append(round1(bench.timeToFirstTokenInSecond)).append("s")
            sb.append(" · prefill ").append(round1(bench.lastPrefillTokensPerSecond)).append(" tok/s")
            sb.append(" · decode ").append(round1(bench.lastDecodeTokensPerSecond)).append(" tok/s")
        }
        sb.append(" · ").append(wallMs).append("ms")
        return sb.toString()
    }

    /** Round to one decimal, dropping a trailing ".0". */
    private fun round1(v: Double): String {
        val r = Math.round(v * 10.0) / 10.0
        return if (r == Math.floor(r) && !r.isInfinite()) {
            r.toLong().toString()
        } else {
            String.format(java.util.Locale.US, "%.1f", r)
        }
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
            npuChatConversation?.close()
        } catch (t: Throwable) {
            Log.w(NPU_TAG, "chat conversation close failed", t)
        }
        try {
            npuEngine?.close()
        } catch (t: Throwable) {
            Log.w(NPU_TAG, "engine close failed", t)
        }
        npuConversation = null
        npuChatConversation = null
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
