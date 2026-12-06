package com.aetheria.aura.actions

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.provider.ContactsContract
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.math.abs

/**
 * Sealed class representing possible actions that Aura can execute.
 * Parsed from JSON format: {"action":"<name>","args":{...}}
 * Also provides parseFromModelText() for extracting the first balanced
 * {...} from messy model output (prose, markdown fences, etc.).
 */
sealed class AuraAction {

    /** Action to open an app by matching the target against installed app labels */
    data class OpenApp(val target: String) : AuraAction()

    /** Action to open a URL in a browser */
    data class OpenUrl(val url: String) : AuraAction()

    /** Action to make a phone call */
    data class Call(val phoneNumber: String) : AuraAction()

    /** Action to send an SMS */
    data class SendSms(val phoneNumber: String, val message: String?) : AuraAction()

    /** Action to speak/text */
    data class Say(val text: String) : AuraAction()

    /** Unknown or unrecognized action */
    object Unknown : AuraAction()

    /** Parse a JSON string into an AuraAction sealed class. */
    @JvmStatic
    fun parse(json: String): AuraAction {
        return try {
            val obj = JSONObject(json)
            val action = obj.getString("action")
            val args = obj.optJSONObject("args")

            return when (action) {
                "open_app" -> {
                    val target = args?.getString("target") ?: ""
                    AuraAction.OpenApp(target)
                }
                "open_url" -> {
                    val url = args?.getString("url") ?: ""
                    AuraAction.OpenUrl(url)
                }
                "call" -> {
                    val phone = args?.getString("phone") ?: ""
                    AuraAction.Call(phone)
                }
                "send_sms" -> {
                    val phone = args?.getString("phone") ?: ""
                    val msg = args?.getString("message")
                    AuraAction.SendSms(phone, msg)
                }
                "say" -> {
                    val text = args?.getString("text") ?: ""
                    AuraAction.Say(text)
                }
                else -> AuraAction.Unknown
            }
        } catch (e: Exception) {
            // Parsing failure returns Unknown
            AuraAction.Unknown
        }
    }

    /** Extract the FIRST balanced {@code {...}} from messy model output.
     *  Handles prose, markdown fences (``` ... ```), inline code, and garbage.
     *  Returns Unknown if no valid action JSON can be found.
     */
    @JvmStatic
    fun parseFromModelText(raw: String): AuraAction {
        if (raw.isBlank()) return Unknown

        val trimmed = raw.trim()

        // Try JSON parse first (clean output)
        try {
            return parse(trimmed)
        } catch (e: Exception) {
            // continue to text extraction
        }

        // Remove markdown code fences ``` ... ```
        val noFences = trimmed.replace(Regex("^```"), "").replaceRegex("```$"), "").trim()

        // Try to find the first balanced {...} block
        // Scan for '{' and match with '}' keeping nesting
        val startIdx = noFences.indexOf('{')
        if (startIdx < 0) return Unknown

        var depth = 0
        var endIdx = -1
        for (i in startIdx until noFences.length) {
            char c = noFences[i]
            if (c == '{') depth++
            else if (c == '}') {
                depth--
                if (depth == 0) {
                    endIdx = i
                    break
                }
            }
        }

        if (endIdx < 0) return Unknown

        val candidate = noFences.substring(startIdx, endIdx + 1).trim()
        try {
            return parse(candidate)
        } catch (e: Exception) {
            // fallback: try extracting just the action field
            val actionMatch = candidate.matchRegex("\"action\"\\s*:\\s*\"([^\"]+)\"")
            if (actionMatch?.size == 2) {
                try {
                    return parse("{ \"action\": \"${actionMatch[1]}\" }")
                } catch (e2: Exception) {
                    // ignore
                }
            }
            return Unknown
        }
    }
}