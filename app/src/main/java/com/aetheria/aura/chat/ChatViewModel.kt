package com.aetheria.aura.chat

import android.app.Application
import android.content.pm.PackageManager
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aetheria.aura.accessibility.AuraAccessibilityService
import com.aetheria.aura.actions.AgentAction
import com.aetheria.aura.actions.AgentActionResult
import com.aetheria.aura.avatar.ChatMessage
import com.aetheria.aura.geniex.GenieXInferenceEngine
import com.aetheria.aura.models.ModelTier
import com.aetheria.aura.models.TierRouter
import com.aetheria.aura.safety.SafetyLayer
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Chat state holder for the Aura home screen.
 *
 * Multi-conversation (Chat33): transcripts live in one JSON file per
 * conversation under files/chats/, and the shell opens on the recent-chats
 * list. Each turn is persisted to the ACTIVE conversation; switching
 * conversations reloads both the UI transcript and the engine's context.
 *
 * The ViewModel never executes device commands: routing stays in CommandRouter
 * and execution in MainActivity (both code, never model output).
 */
class ChatViewModel(application: Application) : AndroidViewModel(application) {

    private val engine = GenieXInferenceEngine.getInstance(application)
    private val store = ChatHistoryStore(application)
    private var currentJob: Job? = null

    /** The conversation on screen right now; null while the list is open. */
    private var conversationId: String? = null

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy

    /** Last chat text submitted — used by the "retry" command on an error. */
    var lastChatText: String? = null
        private set

    /** Recent conversations, newest first — feeds the chat-list screen. */
    fun conversations() = store.loadIndex()

    fun currentConversationId(): String? = conversationId

    /**
     * Open an existing conversation: UI transcript + engine context both
     * come from this conversation only.
     */
    fun openConversation(id: String) {
        val restored = migrateLegacyTranscript(store.load(id))
        conversationId = id
        _messages.value = restored
        feedEngine(restored)
        persist()
        Log.i(TAG, "opened conversation $id (${restored.size} messages)")
    }

    /**
     * Chat35: one-time repair of legacy bubbles written by older builds:
     *  - "Spoke: …" prefix stripped (Say used to wrap replies in it; the user
     *    saw the wrapper, not the reply);
     *  - raw {"action": …} model bubbles dropped (never show JSON to the user);
     *  - app status lines persisted on the user's side ("Scrolled: …",
     *    "Action failed: …") flipped to Eve's side.
     * Returns the migrated list unchanged when nothing needed fixing.
     */
    private fun migrateLegacyTranscript(messages: List<ChatMessage>): List<ChatMessage> {
        fun isActionJson(t: String): Boolean {
            val s = t.trim()
            return s.startsWith("{") && s.endsWith("}") &&
                try { org.json.JSONObject(s).has("action") } catch (_: Throwable) { false }
        }
        var changed = 0
        val out = ArrayList<ChatMessage>(messages.size)
        for (m in messages) {
            var msg = m
            if (!msg.isStats) {
                if (!msg.fromUser && msg.text.startsWith("Spoke: ")) {
                    msg = msg.copy(text = msg.text.removePrefix("Spoke: "))
                    changed++
                }
                if (!msg.fromUser && isActionJson(msg.text)) {
                    changed++
                    continue
                }
                if (msg.fromUser &&
                    (msg.text.startsWith("Scrolled:") || msg.text.startsWith("Action failed:"))
                ) {
                    msg = msg.copy(fromUser = false)
                    changed++
                }
            }
            out.add(msg)
        }
        if (changed > 0) Log.i(TAG, "legacy transcript migrated: $changed fix(es)")
        return if (changed > 0) out else messages
    }

    /** Start a fresh, empty conversation (a new id, nothing restored). */
    fun newConversation() {
        conversationId = store.newId()
        _messages.value = emptyList()
        engine.resetHistory()
        Log.i(TAG, "new conversation $conversationId")
    }

    /**
     * Feed [messages] into the engine as context, with the sanitizing from
     * the Chat27/30 forensics: never send blank assistant turns, known
     * sentinel replies, prompt echoes, or runs of identical replies.
     */
    private fun feedEngine(messages: List<ChatMessage>) {
        engine.resetHistory()
        fun isPromptEcho(m: ChatMessage): Boolean {
            if (m.fromUser || m.isStats) return false
            return m.text.startsWith("You are Eve") ||
                m.text.startsWith("Your name is Eve") ||
                m.text.contains("prepare calls and texts only through the launcher")
        }
        val pairs = messages
            .filterNot { it.isStats }
            .filterNot { it.fromUser && it.text.isBlank() }
            .filterNot {
                !it.fromUser && (it.text.isBlank() || it.text == "(the model returned no text)")
            }
            .filterNot(::isPromptEcho)
            .map { if (it.fromUser) "user" to it.text else "assistant" to it.text }
        engine.restoreHistory(pairs)
    }

    /** One conversational turn: user text -> shared engine -> reply + stats. */
    fun submitChat(text: String) {
        if (text.isBlank() || _busy.value) return
        lastChatText = text
        append(ChatMessage(fromUser = true, text = text))
        persist()  // save after user message
        _busy.value = true
        val bubbleIndex = _messages.value.size
        append(ChatMessage(fromUser = false, text = ""))
        // Chat91: no preload at app start — the first turn pays the NPU load.
        // Say so in the bubble instead of showing a blank bubble ("Loading…").
        if (!engine.isLoaded) {
            _messages.update { list ->
                list.mapIndexed { i, m -> if (i == bubbleIndex) m.copy(text = "Loading…") else m }
            }
        }

        val job = viewModelScope.launch {
            val reply = try {
                engine.chat(text) { token ->
                    _messages.update { list ->
                        list.mapIndexed { i, m ->
                            if (i == bubbleIndex) {
                                val cur = m.text
                                m.copy(text = if (cur == "Loading…") token else cur + token)
                            } else m
                        }
                    }
                }
            } catch (t: Throwable) {
                com.aetheria.aura.geniex.ChatReply.error(
                    "${t.javaClass.simpleName}: ${t.message}"
                )
            }
            // Chat83: if the model returned an action JSON, execute it instead
            // of showing raw JSON in the bubble.
            Log.i("AURA_CHAT_VM", "parseModelAction input rawText='${reply.rawText}'")
            val action = parseModelAction(reply.rawText)
            Log.i("AURA_CHAT_VM", "parseModelAction result=$action")
            if (action != null) {
                val ctx: android.app.Application = getApplication()
                val execResult: AgentActionResult = try {
                    action.execute(
                        ctx,
                        ctx.getPackageManager(),
                        SafetyLayer.currentAutonomy
                    )
                } catch (e: Exception) {
                    AgentActionResult.Error("Action threw: ${e.message}")
                }
                val resultText = when (execResult) {
                    is AgentActionResult.Success -> execResult.message ?: "Done."
                    is AgentActionResult.Error -> "Action failed: ${execResult.reason}"
                    is AgentActionResult.ConfirmationNeeded -> "Confirmation required: ${execResult.reason}"
                }
                Log.i("AURA_CHAT_VM", "turn_log action_parsed=$action dispatched=$execResult resultText='$resultText'")
                _messages.update { list ->
                    list.mapIndexed { i, m ->
                        if (i == bubbleIndex) m.copy(text = resultText) else m
                    }
                }
            } else {
                // Chat84: never render raw action JSON as a bubble.
                val displayText = sanitizeModelText(reply.rawText, reply.text, reply.isError)
                Log.i("AURA_CHAT_VM", "turn_log action_parsed=null dispatched=false resultText='$displayText'")
                _messages.update { list ->
                    list.mapIndexed { i, m ->
                        if (i == bubbleIndex) m.copy(text = displayText) else m
                    }
                }
                if (reply.statsLine.isNotBlank()) {
                    append(ChatMessage(fromUser = false, text = reply.statsLine, isStats = true))
                }
            }

            _busy.value = false
            persist()
        }
        currentJob = job
    }

    /** Stop the in-flight generation immediately (stop button / "Eve, stop"). */
    fun stop() {
        currentJob?.cancel()
        viewModelScope.launch { engine.stopGeneration() }
        _busy.value = false
    }

    /** Add a message produced outside the model (local command results, errors). */
    fun appendLocal(fromUser: Boolean, text: String) {
        append(ChatMessage(fromUser = fromUser, text = text))
        persist()
    }

    /** Forget everything on screen and in the engine, keep the same chat. */
    fun clearHistory() {
        _messages.value = emptyList()
        engine.resetHistory()
        persist()
    }

    fun deleteConversation(id: String) {
        store.delete(id)
        if (id == conversationId) {
            conversationId = null
            _messages.value = emptyList()
            engine.resetHistory()
        }
    }

    private fun append(m: ChatMessage) {
        _messages.update { it + m }
    }

    /** Parse model output JSON into an AgentAction, or null if not an action.
     *  Delegates to ModelActionParser for the shared UI entry point. */
    private fun parseModelAction(raw: String): AgentAction? = ModelActionParser.parse(raw)

    /** Sanitize model output text so the bubble never shows raw JSON action objects.
     *  Delegates to ModelActionParser.sanitize for the shared UI entry point. */
    private fun sanitizeModelText(raw: String, text: String, isError: Boolean): String =
        ModelActionParser.sanitize(raw, text, isError)

    private fun persist() {
        conversationId?.let { store.save(it, _messages.value) }
    }

    companion object {
        private const val TAG = "AURA_CHAT_VM"
    }
}