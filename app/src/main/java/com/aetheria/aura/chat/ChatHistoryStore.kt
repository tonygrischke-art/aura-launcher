package com.aetheria.aura.chat

import android.content.Context
import android.util.Log
import com.aetheria.aura.avatar.ChatMessage
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File

/**
 * Chat transcript persistence: app-private JSON on disk.
 *
 * Format (filesDir/chat_history.json):
 *   [{"fromUser":true,"text":"hi","isStats":false}, ...]
 *
 * Reads tolerate a missing or corrupt file (start fresh, never crash);
 * writes are atomic (tmp file + rename).
 */
class ChatHistoryStore(context: Context) {

    private val file = File(context.filesDir, FILE_NAME)

    fun load(): List<ChatMessage> {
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
            Log.w(TAG, "chat history unreadable, starting fresh: ${e.message}")
            emptyList()
        } catch (e: Exception) {
            Log.w(TAG, "chat history load failed: ${e.message}")
            emptyList()
        }
    }

    fun save(messages: List<ChatMessage>) {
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
            val tmp = File(file.parentFile, "$FILE_NAME.tmp")
            tmp.writeText(arr.toString())
            if (!tmp.renameTo(file)) {
                file.writeText(arr.toString())
                tmp.delete()
            }
        } catch (e: Exception) {
            Log.w(TAG, "chat history save failed: ${e.message}")
        }
    }

    companion object {
        private const val TAG = "AURA_CHAT_STORE"
        const val FILE_NAME = "chat_history.json"
    }
}