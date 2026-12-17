package com.aetheria.aura.chat

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aetheria.aura.avatar.ChatMessage
import com.aetheria.aura.geniex.GenieXInferenceEngine
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Chat state holder for the Aura home screen (Chat19).
 *
 * Owns the transcript, talks to the ONE GenieX engine, and persists every
 * message to app-private storage after each change so the conversation
 * survives app switches and process death. On startup the transcript is
 * restored from disk and pushed back into the engine as context, so the model
 * still knows what was said after a relaunch.
 *
 * The ViewModel never executes device commands: routing stays in CommandRouter
 * and execution in MainActivity (both code, never model output).
 */
class ChatViewModel(application: Application) : AndroidViewModel(application) {

    private val engine = GenieXInferenceEngine.getInstance(application)
    private val store = ChatHistoryStore(application)
    private var currentJob: Job? = null

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy

    /** Last chat text submitted — used by the "retry" command on an error. */
    var lastChatText: String? = null
        private set

    init {
        val restored = store.load()
        if (restored.isNotEmpty()) {
            // Drop system-prompt echoes from history: the model parrots them
            // verbatim when asked "who are you". Signatures from the old and
            // new system prompts, never legitimate short answers.
            fun isPromptEcho(m: ChatMessage): Boolean {
                if (m.fromUser || m.isStats) return false
                return m.text.startsWith("You are Aura") ||
                    m.text.startsWith("Your name is Aura") ||
                    m.text.contains("prepare calls and texts only through the launcher")
            }
            val clean = restored.filterNot(::isPromptEcho)
            _messages.value = clean
            engine.restoreHistory(
                clean.filterNot { it.isStats }
                    // Never feed known sentinel/blank replies back as model
                    // context — they poison the prompt (Chat27 forensics).
                    .filterNot {
                        !it.fromUser && it.text.isBlank() ||
                            it.text == "(the model returned no text)"
                    }
                    .map {
                        if (it.fromUser) "user" to it.text else "assistant" to it.text
                    }
            )
            Log.i(TAG, "restored ${clean.size} messages from disk" +
                if (clean.size < restored.size) " (dropped ${restored.size - clean.size} prompt echoes)" else "")
        }
    }

    /** One conversational turn: user text -> shared engine -> reply + stats. */
    fun submitChat(text: String) {
        if (text.isBlank() || _busy.value) return
        lastChatText = text
        append(ChatMessage(fromUser = true, text = text))
        _busy.value = true
        val bubbleIndex = _messages.value.size
        append(ChatMessage(fromUser = false, text = ""))

        val job = viewModelScope.launch {
            val reply = try {
                engine.chat(text) { token ->
                    _messages.update { list ->
                        list.mapIndexed { i, m ->
                            if (i == bubbleIndex) m.copy(text = m.text + token) else m
                        }
                    }
                }
            } catch (t: Throwable) {
                com.aetheria.aura.geniex.ChatReply.error(
                    "${t.javaClass.simpleName}: ${t.message}"
                )
            }
            _messages.update { list ->
                list.mapIndexed { i, m ->
                    if (i == bubbleIndex) {
                        // Plain-word error + Retry affordance (Stage 1).
                        val text = when {
                            reply.isError -> reply.text + " — say 'retry' to try again."
                            else -> reply.text.ifBlank { "(the model returned no text)" }
                        }
                        m.copy(text = text)
                    } else m
                }
            }
            if (reply.statsLine.isNotBlank()) {
                append(ChatMessage(fromUser = false, text = reply.statsLine, isStats = true))
            }
            _busy.value = false
            store.save(_messages.value)
        }
        currentJob = job
    }

    /** Stop the in-flight generation immediately (stop button / "Aura, stop"). */
    fun stop() {
        currentJob?.cancel()
        viewModelScope.launch { engine.stopGeneration() }
        _busy.value = false
    }

    /** Add a message produced outside the model (local command results, errors). */
    fun appendLocal(fromUser: Boolean, text: String) {
        append(ChatMessage(fromUser = fromUser, text = text))
        store.save(_messages.value)
    }

    fun clearHistory() {
        _messages.value = emptyList()
        engine.resetHistory()
        store.save(emptyList())
    }

    private fun append(m: ChatMessage) {
        _messages.update { it + m }
    }

    companion object {
        private const val TAG = "AURA_CHAT_VM"
    }
}