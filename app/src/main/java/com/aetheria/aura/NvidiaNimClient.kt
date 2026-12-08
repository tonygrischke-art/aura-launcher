package com.aetheria.aura

import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject

object NvidiaNimClient {
    fun parseChatCompletion(json: String): String? {
        try {
            val obj = JSONObject(json)
            val choices = obj.getJSONArray("choices")
            if (choices.length() == 0) return null
            val choice = choices.getJSONObject(0)
            val msg = choice.getJSONObject("message")
            return msg.getString("content")
        } catch (e: Exception) {
            return null
        }
    }

    fun chat(system: String, user: String, apiKey: String, model: String): String? {
        return try {
            val url = URL("https://integrate.api.nvidia.com/v1/chat/completions")
            val conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.setRequestProperty("Authorization", "Bearer $apiKey")
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setDoOutput(true)
            conn.connectTimeout = 15000
            conn.readTimeout = 30000

            val body = JSONObject().apply {
                put("model", model)
                put("messages", listOf(
                    JSONObject().apply { put("role", "system"); put("content", system) },
                    JSONObject().apply { put("role", "user"); put("content", user) }
                ))
                put("temperature", 0)
                put("max_tokens", 200)
            }

            val os = conn.outputStream
            os.write(body.toString().toByteArray(java.nio.charset.StandardCharsets.UTF_8))
            os.flush()
            os.close()

            if (conn.responseCode != 200) return null

            val rd = BufferedReader(
                InputStreamReader(conn.inputStream, java.nio.charset.StandardCharsets.UTF_8)
            )
            val response = rd.use { it.readText() }
            rd.close()

            parseChatCompletion(response)
        } catch (e: Exception) {
            null
        }
    }
}
