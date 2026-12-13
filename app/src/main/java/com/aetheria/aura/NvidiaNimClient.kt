package com.aetheria.aura

import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONArray
import org.json.JSONObject

object NvidiaNimClient {
    fun parseChatCompletion(json: String): String? = try {
        val msg = JSONObject(json).getJSONArray("choices").getJSONObject(0).getJSONObject("message")
        if (msg.isNull("content")) null else msg.getString("content")
    } catch (e: Exception) {
        null
    }

    private fun message(role: String, content: String) =
        JSONObject().put("role", role).put("content", content)

    /** Returns HTTP code and body. */
    private fun post(messages: JSONArray, apiKey: String, model: String): Pair<Int, String> {
        val conn = URL("https://integrate.api.nvidia.com/v1/chat/completions").openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.setRequestProperty("Authorization", "Bearer ${apiKey.trim()}")
        conn.setRequestProperty("Content-Type", "application/json")
        conn.doOutput = true
        conn.connectTimeout = 15000
        conn.readTimeout = 90000
        val body = JSONObject().put("model", model.trim()).put("messages", messages).put("max_tokens", 2048)
        conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val stream = if (code == 200) conn.inputStream else conn.errorStream
        return code to (stream?.bufferedReader()?.use { it.readText() } ?: "")
    }

    /** Chat with history (true = user). Always returns text to show, including errors. */
    fun ask(history: List<Pair<Boolean, String>>, apiKey: String, model: String): String {
        if (apiKey.isBlank()) return "No API key yet. Tap the gear, paste it and Save."
        return try {
            val messages = JSONArray().put(message("system",
                "You are Aura, a phone assistant. Answer briefly. You cannot text, call, open apps or control the phone. Never say you did; say it was not done."))
            history.forEach { messages.put(message(if (it.first) "user" else "assistant", it.second)) }
            val (code, text) = post(messages, apiKey, model)
            if (code != 200) "NVIDIA error $code: ${text.take(300)}"
            else parseChatCompletion(text) ?: "NVIDIA sent an empty reply"
        } catch (e: Exception) {
            "Connection failed: ${e.message}"
        }
    }

    fun chat(system: String, user: String, apiKey: String, model: String): String? = try {
        val messages = JSONArray().put(message("system", system)).put(message("user", user))
        val (code, text) = post(messages, apiKey, model)
        if (code == 200) parseChatCompletion(text) else null
    } catch (e: Exception) {
        null
    }
}
