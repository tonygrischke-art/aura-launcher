package com.aetheria.aura.persona

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.io.File

/** Editable persona for Eve's speaking style.
 *
 * Stored at filesDir/persona.json:
 *   {"style":"spoken","customText":""}
 *
 * Styles:
 *   spoken   - Short spoken-style replies, contractions, no "How can I assist you",
 *              asks one follow-up only when she needs it. (Default)
 *   formal   - More formal, complete sentences.
 *   brief    - Very short answers.
 *   custom   - Uses customText from the file.
 */
object Persona {
    private const val TAG = "AURA_PERSONA"
    private const val FILE_NAME = "persona.json"

    private fun file(ctx: Context) = File(ctx.filesDir, FILE_NAME)

    /** All available styles. */
    val styles: List<PersonaStyle> = listOf(
        PersonaStyle("spoken", "Spoken", "Short, conversational replies with contractions. She asks one follow-up only when she needs it."),
        PersonaStyle("formal", "Formal", "Complete, formal sentences."),
        PersonaStyle("brief", "Brief", "Very short answers."),
        PersonaStyle("custom", "Custom", "Your own persona text.")
    )

    /** Current style loaded from disk, or "spoken" as default. */
    fun currentStyle(ctx: Context): String {
        return load(ctx).style
    }

    /** Current custom text loaded from disk. */
    fun currentCustomText(ctx: Context): String {
        return load(ctx).customText
    }

    /** Save the chosen style (and optional custom text). */
    fun saveStyle(ctx: Context, style: String, customText: String = "") {
        try {
            val o = JSONObject()
            o.put("style", style)
            o.put("customText", customText)
            file(ctx).writeText(o.toString())
            Log.i(TAG, "saved persona style=$style")
        } catch (e: Exception) {
            Log.w(TAG, "save failed: ${e.message}")
        }
    }

    /** Build the persona instruction text appended to the system prompt. */
    fun instruction(ctx: Context): String {
        val p = load(ctx)
        return when (p.style) {
            "spoken" ->
                "Speak in a short, conversational style. Use contractions. " +
                "Never say \"How can I assist you\". " +
                "Ask at most one follow-up question, and only when you genuinely need more information."
            "formal" ->
                "Speak in formal, complete sentences. " +
                "Avoid contractions. " +
                "Answer politely and thoroughly."
            "brief" ->
                "Be very brief. Short answers only."
            "custom" ->
                if (p.customText.isNotBlank()) p.customText else "spoken"
            else -> "spoken"
        }
    }

    private fun load(ctx: Context): PersonaData {
        return try {
            val f = file(ctx)
            if (!f.exists()) return PersonaData("spoken", "")
            val o = JSONObject(f.readText())
            PersonaData(
                style = o.optString("style", "spoken"),
                customText = o.optString("customText", "")
            )
        } catch (e: Exception) {
            Log.w(TAG, "load failed: ${e.message}")
            PersonaData("spoken", "")
        }
    }
}

/** A selectable persona style shown in the Settings picker. */
data class PersonaStyle(
    val id: String,
    val label: String,
    val description: String
)

/** Raw loaded persona data. */
private data class PersonaData(
    val style: String,
    val customText: String
)
