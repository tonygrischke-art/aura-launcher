package com.aetheria.aura.chat

import android.content.Context
import android.util.Log
import com.aetheria.aura.avatar.ChatMessage
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File

/**
 * Multi-conversation transcript persistence (Chat33).
 *
 * Layout under filesDir:
 *   chats/index.json    [{"id","title","updatedAt"}, ...]
 *   chats/<id>.json     the transcript, same shape as the old flat file
 *
 * Migration: the old single chat_history.json is imported as one
 * conversation on first read, so no history is ever lost.
 *
 * Reads tolerate missing or corrupt files (start fresh, never crash);
 * writes are atomic (tmp file + rename).
 */
class ChatHistoryStore(context: Context) {

    private val root = File(context.filesDir, "chats").apply { mkdirs() }
    private val indexFile = File(root, "index.json")

    /** The old single-file layout, kept for migration. */
    private val legacyFile = File(context.filesDir, "chat_history.json")

    // ------------------------------------------------------------- index

    fun loadIndex(): List<Conversation> {
        migrateLegacyOnce()
        if (!indexFile.exists()) return emptyList()
        return try {
            val arr = JSONArray(indexFile.readText())
            val out = mutableListOf<Conversation>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val id = o.optString("id", "")
                if (id.isBlank()) continue
                out.add(
                    Conversation(
                        id = id,
                        title = o.optString("title", "New chat"),
                        updatedAt = o.optLong("updatedAt", 0L)
                    )
                )
            }
            out.sortedByDescending { it.updatedAt }
        } catch (e: JSONException) {
            Log.w(TAG, "index unreadable, starting fresh: ${e.message}")
            emptyList()
        }
    }

    private fun saveIndex(list: List<Conversation>) {
        try {
            val arr = JSONArray()
            list.forEach { c ->
                arr.put(
                    JSONObject()
                        .put("id", c.id)
                        .put("title", c.title)
                        .put("updatedAt", c.updatedAt)
                )
            }
            atomic(indexFile, arr.toString())
        } catch (e: Exception) {
            Log.w(TAG, "index save failed: ${e.message}")
        }
    }

    // ---------------------------------------------------------- transcripts

    fun load(id: String): List<ChatMessage> {
        migrateLegacyOnce()
        val file = file(id)
        if (!file.exists()) return emptyList()
        return try {
            val arr = JSONArray(file.readText())
            val out = mutableListOf<ChatMessage>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(
                    ChatMessage(
                        fromUser = o.optBoolean("fromUser", false),
                        text = o.optString("text", ""),
                        isStats = o.optBoolean("isStats", false)
                    )
                )
            }
            out
        } catch (e: JSONException) {
            Log.w(TAG, "chat $id unreadable, starting fresh: ${e.message}")
            emptyList()
        } catch (e: Exception) {
            Log.w(TAG, "chat $id load failed: ${e.message}")
            emptyList()
        }
    }

    fun save(id: String, messages: List<ChatMessage>) {
        try {
            val arr = JSONArray()
            messages.forEach { m ->
                arr.put(
                    JSONObject()
                        .put("fromUser", m.fromUser)
                        .put("text", m.text)
                        .put("isStats", m.isStats)
                )
            }
            atomic(file(id), arr.toString())
            // Title: first user message of the conversation.
            val firstUser = messages.firstOrNull { it.fromUser && it.text.isNotBlank() }?.text
            val index = loadIndex().toMutableList()
            val pos = index.indexOfFirst { it.id == id }
            val entry = Conversation(
                id = id,
                title = firstUser?.take(48)?.trim()
                    ?: index.getOrNull(pos)?.title ?: "New chat",
                updatedAt = System.currentTimeMillis()
            )
            if (pos >= 0) index[pos] = entry else index.add(entry)
            saveIndex(index)
        } catch (e: Exception) {
            Log.w(TAG, "chat $id save failed: ${e.message}")
        }
    }

    fun delete(id: String) {
        file(id).delete()
        saveIndex(loadIndex().filterNot { it.id == id })
    }

    fun newId(): String = "c" + System.currentTimeMillis().toString(36)

    // ------------------------------------------------------------- migration

    private var migrated = false

    private fun migrateLegacyOnce() {
        if (migrated) return
        migrated = true
        if (!legacyFile.exists()) return
        if (indexFile.exists()) {
            legacyFile.delete() // already imported once
            return
        }
        try {
            val id = "legacy"
            legacyFile.copyTo(file(id), overwrite = true)
            legacyFile.delete()
            val msgs = load(id)
            val firstUser = msgs.firstOrNull { it.fromUser && it.text.isNotBlank() }?.text
            saveIndex(
                listOf(
                    Conversation(
                        id = id,
                        title = firstUser?.take(48)?.trim() ?: "Earlier chat",
                        updatedAt = System.currentTimeMillis()
                    )
                )
            )
            Log.i(TAG, "migrated legacy chat_history.json -> chats/legacy.json")
        } catch (e: Exception) {
            Log.w(TAG, "legacy migration failed: ${e.message}")
        }
    }

    // ------------------------------------------------------------- internals

    private fun file(id: String) = File(root, "$id.json")

    private fun atomic(target: File, text: String) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(target)) {
            target.writeText(text)
            tmp.delete()
        }
    }

    data class Conversation(val id: String, val title: String, val updatedAt: Long)

    companion object {
        private const val TAG = "AURA_CHAT_STORE"
        const val FILE_NAME = "chat_history.json"
    }
}