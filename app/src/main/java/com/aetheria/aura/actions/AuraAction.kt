package com.aetheria.aura.actions

import org.json.JSONObject

/** Actions Aura can execute. JSON format: {"action":"<name>","args":{...}} */
sealed class AuraAction {

    data class OpenApp(val target: String) : AuraAction()
    data class OpenUrl(val url: String) : AuraAction()
    data class Call(val phoneNumber: String) : AuraAction()
    data class SendSms(val phoneNumber: String, val message: String?) : AuraAction()
    data class Say(val text: String) : AuraAction()
    data class DumpScreen(val format: String = "json") : AuraAction()
    data class Tap(val label: String) : AuraAction()
    object Unknown : AuraAction()

    companion object {

        /** Parse a clean JSON string. Returns Unknown on any failure. */
        @JvmStatic
        fun parse(json: String): AuraAction {
            return try {
                val obj = JSONObject(json)
                val args = obj.optJSONObject("args")
                when (obj.getString("action")) {
                    "open_app" -> args?.optString("target")?.takeIf { it.isNotBlank() }?.let { OpenApp(it) } ?: Unknown
                    "open_url" -> args?.optString("url")?.takeIf { it.isNotBlank() }?.let { OpenUrl(it) } ?: Unknown
                    "call" -> args?.optString("phone")?.takeIf { it.isNotBlank() }?.let { Call(it) } ?: Unknown
                    "send_sms" -> {
                        val phone = args?.optString("phone")?.takeIf { it.isNotBlank() }
                        if (phone == null) Unknown else SendSms(
                            phone,
                            if (args != null && args.has("message")) args.optString("message") else null
                        )
                    }
                    "say" -> args?.optString("text")?.takeIf { it.isNotBlank() }?.let { Say(it) } ?: Unknown
                    "read_screen" -> DumpScreen()
                    "tap" -> args?.optString("label")?.takeIf { it.isNotBlank() }?.let { Tap(it) } ?: Unknown
                    else -> Unknown
                }
            } catch (e: Exception) {
                Unknown
            }
        }

        /** Extract the first balanced {...} from messy model output (prose, fences). */
        @JvmStatic
        fun parseFromModelText(raw: String): AuraAction {
            if (raw.isBlank()) return Unknown
            val text = raw.trim()
            val direct = parse(text)
            if (direct != Unknown) return direct

            val start = text.indexOf('{')
            if (start < 0) return Unknown
            var depth = 0
            var inString = false
            var escaped = false
            var end = -1
            for (i in start until text.length) {
                val c = text[i]
                if (inString) {
                    if (escaped) escaped = false
                    else if (c == '\\') escaped = true
                    else if (c == '"') inString = false
                } else {
                    when (c) {
                        '"' -> inString = true
                        '{' -> depth++
                        '}' -> {
                            depth--
                            if (depth == 0) { end = i; break }
                        }
                    }
                }
            }
            if (end < 0) return Unknown
            return parse(text.substring(start, end + 1))
        }
    }
}