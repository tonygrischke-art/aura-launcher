package com.aetheria.aura.receipts

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * One executed device action, shown as a transient bottom card instead of a chat
 * bubble. Receipts are kept in an in-memory history (newest first, capped) so the
 * user can undo or review them; nothing is persisted to disk.
 *
 * Receipts for pure device toggles (flashlight, DND, media volume) do NOT append a
 * chat bubble — the card is the acknowledgement. Failed actions record no receipt,
 * so the caller can still show the failure text in chat.
 */
data class ActionReceipt(
    val id: Long,
    /** Short label, e.g. "Flashlight ON". */
    val label: String,
    /** Wall-clock execution time, epoch millis. */
    val at: Long,
    /** How long the underlying dispatch took. */
    val durationMs: Long,
    /** Undo handler for reversible actions; null when the action cannot be undone. */
    val undo: (() -> String)?
)

object ActionReceipts {
    private const val MAX_HISTORY = 20

    private var nextId = 1L

    private val _receipts = MutableStateFlow<List<ActionReceipt>>(emptyList())
    /** Newest first. */
    val receipts: StateFlow<List<ActionReceipt>> = _receipts.asStateFlow()

    /**
     * Set when run() records a receipt on the calling thread, consumed by the UI to
     * decide whether to skip the chat bubble. Plain main-thread hand-off — no async.
     */
    @Volatile
    var lastRecorded: ActionReceipt? = null
        private set

    fun record(label: String, durationMs: Long, undo: (() -> String)?): ActionReceipt {
        val r = ActionReceipt(
            id = nextId++,
            label = label,
            at = System.currentTimeMillis(),
            durationMs = durationMs,
            undo = undo
        )
        _receipts.value = (listOf(r) + _receipts.value).take(MAX_HISTORY)
        lastRecorded = r
        return r
    }

    /** Run (and remove) the undo handler for [id]. Returns the outcome text for display. */
    fun undo(id: Long): String {
        val r = _receipts.value.firstOrNull { it.id == id }
            ?: return "Receipt expired."
        val handler = r.undo ?: return "Nothing to undo."
        val out = try {
            handler()
        } catch (e: Exception) {
            "Undo failed: ${e.message}"
        }
        // The action is reverted, so the receipt has no purpose left in history.
        remove(id)
        return out
    }

    /** Dismiss one receipt without undoing. */
    fun remove(id: Long) {
        _receipts.value = _receipts.value.filterNot { it.id == id }
    }

    fun clear() {
        _receipts.value = emptyList()
    }

    /** Consume [lastRecorded]; see the property doc. */
    fun consumeLastRecorded(): ActionReceipt? {
        val r = lastRecorded
        lastRecorded = null
        return r
    }
}
