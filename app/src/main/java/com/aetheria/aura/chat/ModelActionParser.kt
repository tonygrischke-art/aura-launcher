package com.aetheria.aura.chat

import android.util.Log
import com.aetheria.aura.actions.AgentAction
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonSyntaxException

/**
 * Chat84: parse and sanitize model output for device actions.
 * Extracted from ChatViewModel so the exact code path the UI uses is unit-testable.
 *
 * Contract:
 *  - [parse] returns the AgentAction the model asked for, or null when the model
 *    output is not a recognized action (plain chat, garbage, unknown verb).
 *  - [sanitize] maps a non-executed reply to display text. Action JSON is NEVER
 *    rendered raw: "say" shows only its text, unknown actions show a plain error.
 */
object ModelActionParser {

    private const val TAG = "AURA_CHAT_VM"

    /** Extract the first balanced {...} from messy model output (prose, fences). */
    fun extractFirstJsonObject(raw: String): String {
        val text = raw.trim()
        val start = text.indexOf('{')
        if (start < 0) return ""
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
        if (end < 0) return ""
        return text.substring(start, end + 1)
    }

    /** Read a string field from top level or nested under "args". */
    private fun strField(obj: JsonObject, name: String): String? {
        val top = obj.get(name)
        if (top != null && !top.isJsonNull && top.isJsonPrimitive && top.asString.isNotBlank()) {
            return top.asString
        }
        val args = obj.getAsJsonObject("args")
        if (args != null) {
            val v = args.get(name)
            if (v != null && !v.isJsonNull && v.isJsonPrimitive && v.asString.isNotBlank()) {
                return v.asString
            }
        }
        return null
    }

    private fun intField(obj: JsonObject, name: String, default: Int): Int {
        val top = obj.get(name)
        if (top != null && !top.isJsonNull && top.isJsonPrimitive) {
            return top.asInt
        }
        val args = obj.getAsJsonObject("args")
        if (args != null) {
            val v = args.get(name)
            if (v != null && !v.isJsonNull && v.isJsonPrimitive) {
                return v.asInt
            }
        }
        return default
    }

    /** Parse model output JSON into an AgentAction, or null if not an action. */
    fun parse(raw: String): AgentAction? {
        val clean = extractFirstJsonObject(raw)
        if (clean.isBlank()) return null
        return try {
            val obj = JsonParser.parseString(clean)
            if (!obj.isJsonObject) return null
            val json = obj.asJsonObject
            val actionEl = json.get("action")
            val action = if (actionEl != null && !actionEl.isJsonNull && actionEl.isJsonPrimitive) {
                actionEl.asString
            } else return null
            fun fld(name: String): String? = strField(json, name)
            fun fldInt(name: String, default: Int): Int = intField(json, name, default)

            var normAction = action.lowercase()
            var normDirection = fld("direction")
            when (normAction) {
                "go home", "gohome", "press home" -> normAction = "home"
                "go back", "goback", "press back" -> normAction = "back"
                "scroll down" -> { normAction = "scroll"; normDirection = "down" }
                "scroll up" -> { normAction = "scroll"; normDirection = "up" }
                "scroll left" -> { normAction = "scroll"; normDirection = "left" }
                "scroll right" -> { normAction = "scroll"; normDirection = "right" }
            }
            when (normAction) {
                "back" -> AgentAction.Back
                "home" -> AgentAction.Home
                "tap" -> {
                    val label = fld("label")
                    if (label.isNullOrBlank()) null else AgentAction.SemanticTap(label = label)
                }
                "scroll" -> {
                    val direction = normDirection.orEmpty().takeIf { it.isNotBlank() } ?: "down"
                    val steps = fldInt("steps", 1)
                    AgentAction.Scroll(direction = direction, steps = steps)
                }
                "say" -> {
                    val text = fld("text")
                    if (text.isNullOrBlank()) null else AgentAction.Say(text = text, useTts = false)
                }
                "open_app" -> {
                    val target = fld("target")
                    if (target.isNullOrBlank()) null else AgentAction.OpenApp(target = target)
                }
                "open_url" -> {
                    val url = fld("url")
                    if (url.isNullOrBlank()) null else AgentAction.OpenUrl(url = url)
                }
                "call" -> {
                    val phone = fld("phone")
                    if (phone.isNullOrBlank()) null else AgentAction.Call(phoneNumber = phone)
                }
                "send_sms" -> {
                    val phone = fld("phone")
                    val message = fld("message")
                    if (phone.isNullOrBlank()) null else AgentAction.SendSms(phoneNumber = phone, message = message)
                }
                else -> null
            }
        } catch (e: JsonSyntaxException) {
            Log.i(TAG, "parse exception: JsonSyntaxException: ${e.message}")
            null
        } catch (e: Exception) {
            Log.i(TAG, "parse exception: ${e.javaClass.simpleName}: ${e.message}")
            null
        }
    }

    /** All action verbs the parser recognizes (used to distinguish unknown actions). */
    private val knownVerbs = setOf(
        "say", "go home", "gohome", "home", "go back", "goback", "back",
        "scroll down", "scroll up", "scroll left", "scroll right", "scroll",
        "tap", "open_app", "open_url", "call", "send_sms", "read_screen"
    )

    /**
     * Map a non-executed reply to display text. Never renders raw action JSON:
     *  - error replies get the retry hint,
     *  - "say" shows only its text,
     *  - recognized-but-unhandled and unknown actions show a plain error (logged),
     *  - everything else shows the model's plain text.
     */
    fun sanitize(raw: String, text: String, isError: Boolean): String {
        if (isError) return text + " — say 'retry' to try again."
        if (text.isBlank()) return "(the model returned no text)"
        val clean = extractFirstJsonObject(raw)
        if (clean.isNotBlank()) {
            try {
                val obj = JsonParser.parseString(clean)
                if (obj.isJsonObject) {
                    val json = obj.asJsonObject
                    val actionEl = json.get("action")
                    if (actionEl != null && !actionEl.isJsonNull && actionEl.isJsonPrimitive) {
                        val verb = actionEl.asString.lowercase()
                        if (verb == "say") {
                            val sayText = strField(json, "text") ?: ""
                            return if (sayText.isNotBlank()) sayText else "(empty say action)"
                        }
                        if (verb in knownVerbs) {
                            Log.i(TAG, "turn_log action_unhandled=$verb raw='$clean'")
                            return "I couldn't run that action ($verb)."
                        }
                        Log.i(TAG, "turn_log action_unknown=$verb raw='$clean'")
                        return "I don't know how to do that ($verb)."
                    }
                }
            } catch (e: JsonSyntaxException) {
                // Not valid JSON, fall through to plain text.
            } catch (e: Exception) {
                Log.i(TAG, "sanitize exception: ${e.javaClass.simpleName}: ${e.message}")
            }
        }
        return text
    }
}
