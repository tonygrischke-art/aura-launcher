package com.aetheria.aura

import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONArray
import org.json.JSONObject

object NvidiaNimClient {
    private const val LOCAL = "http://127.0.0.1:8080/v1/chat/completions"
    private const val CLOUD = "https://integrate.api.nvidia.com/v1/chat/completions"
    private const val SYSTEM = "You are Eve, a phone assistant. Answer briefly. " +
        "When the user asks for a phone action, output exactly one JSON object {\"action\":\"<verb>\",...args} and nothing else; " +
        "otherwise answer briefly in plain text. " +
        "Never say you did; say it was not done."

    fun parseChatCompletion(json: String): String? = try {
        val msg = JSONObject(json).getJSONArray("choices").getJSONObject(0).getJSONObject("message")
        if (msg.isNull("content")) null
        else msg.getString("content").replace(Regex("(?s)<think>.*?</think>"), "").trim().ifEmpty { null }
    } catch (e: Exception) {
        null
    }

    private fun message(role: String, content: String) =
        JSONObject().put("role", role).put("content", content)

    /** Returns HTTP code and body. */
    private fun post(url: String, messages: JSONArray, apiKey: String, model: String): Pair<Int, String> {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        if (apiKey.isNotBlank()) conn.setRequestProperty("Authorization", "Bearer ${apiKey.trim()}")
        conn.setRequestProperty("Content-Type", "application/json")
        conn.doOutput = true
        conn.connectTimeout = if (url == LOCAL) 1500 else 15000
        conn.readTimeout = 120000
        val body = JSONObject().put("model", model.trim()).put("messages", messages).put("max_tokens", 1024)
        conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val stream = if (code == 200) conn.inputStream else conn.errorStream
        return code to (stream?.bufferedReader()?.use { it.readText() } ?: "")
    }

    private fun local(messages: JSONArray): String? = try {
        val (code, text) = post(LOCAL, messages, "", "local")
        if (code == 200) parseChatCompletion(text) else null
    } catch (e: Exception) {
        null
    }

    /** Chat with history (true = user). The label says where the answer came from. */
    fun ask(history: List<Pair<Boolean, String>>, apiKey: String, model: String): String {
        return try {
            val messages = JSONArray().put(message("system", SYSTEM))
            history.forEach { messages.put(message(if (it.first) "user" else "assistant", it.second)) }
            val started = System.currentTimeMillis()
            fun secs() = "%.1fs".format((System.currentTimeMillis() - started) / 1000.0)
            local(messages)?.let { return "$it\n\n(on phone, ${secs()})" }
            if (apiKey.isBlank()) return "Phone model is not running and there is no NVIDIA key."
            val (code, text) = post(CLOUD, messages, apiKey, model)
            if (code != 200) "NVIDIA error $code: ${text.take(300)}"
            else (parseChatCompletion(text) ?: "NVIDIA sent an empty reply") + "\n\n(NVIDIA cloud, ${secs()})"
        } catch (e: Exception) {
            "Connection failed: ${e.message}"
        }
    }

    fun chat(system: String, user: String, apiKey: String, model: String): String? = try {
        val messages = JSONArray().put(message("system", system)).put(message("user", user))
        local(messages) ?: post(CLOUD, messages, apiKey, model).let { (code, text) ->
            if (code == 200) parseChatCompletion(text) else null
        }
    } catch (e: Exception) {
        null
    }
}
