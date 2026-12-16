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
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.OpenApiTool
import com.google.ai.edge.litertlm.tool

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

    /** LFM3 Omni has a 4096-token context; recycle before it overflows. */
    private const val CONTEXT_TOKEN_LIMIT = 3500

    /** LFM3 Omni 2B, AOT-compiled for SM8850; only text input is wired here. */
    const val NPU_MODEL_FILE_NAME = "LFM3-Omni-2B_Qualcomm_SM8850.litertlm"

    const val SYSTEM_PROMPT = """You are Aura, an on-device Android assistant.
Return EXACTLY one JSON object with no prose and no markdown fences:
{"action":"<action_name>","args":{"<key>":"<value>"}}
The action must be one of: open_app, open_url, call, send_sms, say, unknown.
If the command cannot be expressed as one of these, use {"action":"unknown","args":{}}."""

    /** Plain chat plus one manually validated device-action tool. */
    const val CHAT_SYSTEM_PROMPT = """You are Aura, a friendly on-device Android assistant running on this phone's NPU.
You can type and hear through the launcher: the user talks, you answer in text. You can act on the phone (open apps, URLs, prepare calls and texts) through validated tools, and they are building web search and screen awareness for you.
Answer ordinary conversation directly with plain text, in one or two short sentences.
Use the device_action tool only for an explicit request to open an app or URL, call a contact, or prepare a text message.
Never use a tool for "call me ..." name requests or for ordinary conversation. No JSON prose or markdown fences.
"""

    /** The SDK exposes the tool call; Aura validates and executes it in MainActivity. */
    private val deviceActionTool = object : OpenApiTool {
        override fun getToolDescriptionJsonString(): String = """
{"name":"device_action","description":"Request a validated Android device action. Use only for an explicit action request, never for conversation or a 'call me <name>' name request.","parameters":{"type":"object","properties":{"action":{"type":"string","enum":["open_app","open_url","call","send_sms"]},"target":{"type":"string","description":"App label, URL, contact name, or phone number"},"message":{"type":"string","description":"Optional SMS body; the user always taps send"}},"required":["action","target"]}}
        """.trimIndent()

        override fun execute(paramsJsonString: String): String =
            """{"status":"manual_validation_required"}"""
    }

    private var npuEngine: Engine? = null
    private var npuConversation: Conversation? = null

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

            // Chat17 wires text only: NPU decoder, no vision/audio backend configuration.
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

            val conv = newConversation(e)
            Log.i(NPU_TAG, "Chat conversation created (alive=${conv.isAlive})")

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

    @OptIn(ExperimentalApi::class)
    private fun newConversation(e: Engine): Conversation = e.createConversation(
        ConversationConfig(
            systemInstruction = Contents.of(CHAT_SYSTEM_PROMPT),
            tools = listOf(tool(deviceActionTool)),
            automaticToolCalling = false
        )
    )

    /** Result of one NPU turn: either an action to run, or a plain text answer. */
    sealed class NpuResult {
        /** The model produced an action Aura should execute (JSON is not shown). */
        data class Action(val action: AuraAction) : NpuResult()

        /** Plain conversation: the model answered with text. */
        data class Chat(val text: String) : NpuResult()
    }

    /**
     * Run one chat turn on the NPU engine (initializes lazily if needed).
     *
     * This is the ONLY path to the model: the model is asked to talk, never to
     * produce an action. Device commands ("open ...", "text ...") are parsed and
     * run in code by CommandRouter before they get here, so plain conversation
     * cannot turn into an invented action.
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

            // Once the conversation approaches the model context, recycle it.
            // The Engine stays loaded, so this does not reload the model.
            if (conv.getTokenCount() > CONTEXT_TOKEN_LIMIT) {
                Log.i(NPU_TAG, "chat conversation at ${conv.getTokenCount()} tokens, recycling")
                recycleChatConversation()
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

            lastNpuError = null
            actionFromToolCall(message, prompt)?.let { return NpuResult.Action(it) }
            return NpuResult.Chat(reply)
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

    /** Convert the SDK tool call without executing arbitrary model-supplied code. */
    private fun actionFromToolCall(message: Message, prompt: String): AuraAction? {
        val call = message.toolCalls.firstOrNull() ?: return null
        Log.i(NPU_TAG, "Tool call: ${call.name}")
        if (call.name != "device_action") {
            return AuraAction.Say("I can't validate that requested action.")
        }
        val action = call.arguments["action"]?.toString()?.trim()?.lowercase()
        val target = call.arguments["target"]?.toString()?.trim().orEmpty()
        val body = call.arguments["message"]?.toString()
        if (target.isBlank()) return AuraAction.Say("I couldn't validate that device action.")

        // A name request must never become a dial action even if the model
        // ignores the router and emits a call tool invocation.
        if (action == "call" && Regex("^call\\s+me\\b", RegexOption.IGNORE_CASE).containsMatchIn(prompt)) {
            Log.w(NPU_TAG, "Blocked call tool for self-reference/name request")
            return AuraAction.Say("No call placed. That was a name request, not a contact to dial.")
        }
        return when (action) {
            "open_app" -> AuraAction.OpenApp(target)
            "open_url" -> AuraAction.OpenUrl(target)
            "call" -> AuraAction.Call(target)
            "send_sms" -> AuraAction.SendSms(target, body)
            else -> AuraAction.Say("I couldn't validate that device action.")
        }
    }

    /** Recycle the chat conversation, keeping the Engine loaded. */
    @OptIn(ExperimentalApi::class)
    private fun recycleChatConversation() {
        val e = npuEngine ?: return
        try {
            npuConversation?.close()
        } catch (t: Throwable) {
            Log.w(NPU_TAG, "chat conversation close failed", t)
        }
        npuConversation = newConversation(e)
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
