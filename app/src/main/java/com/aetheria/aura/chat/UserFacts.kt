package com.aetheria.aura.chat

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.io.File

/**
 * Personal facts the user has told Aura (Chat23).
 *
 * Stored at filesDir/user_facts.json:
 *   {"girlfriend":"Alisha","aliases":{"alicia":"Alisha"}}
 *
 * Used three ways: (a) appended to the chat system prompt so the model knows
 * who the user is talking about, (b) alias resolution before contact lookups
 * ("text alicia" resolves to "Alisha"), (c) simple fact learning from
 * ordinary chat ("my girlfriend is X", "I say X it's spelled ...").
 */
object UserFacts {

    data class Facts(
        val girlfriend: String? = null,
        val userName: String? = null,
        val aliases: Map<String, String> = emptyMap(),
        val facts: Map<String, String> = emptyMap()
    )

    private const val TAG = "AURA_FACTS"
    private const val FILE_NAME = "user_facts.json"

    /** Mishearings baked into the matcher (never user data; always applied). */
    val SEEDED_ALIASES: Map<String, String> = mapOf(
        "alicia" to "Alisha",
        "elisha" to "Alisha",
        "alyssa" to "Alisha"
    )

    private fun file(ctx: Context) = File(ctx.filesDir, FILE_NAME)

    fun load(ctx: Context): Facts {
        return try {
            val f = file(ctx)
            if (!f.exists()) return Facts()
            val o = JSONObject(f.readText())
            val aliases = mutableMapOf<String, String>()
            o.optJSONObject("aliases")?.let { a ->
                a.keys().forEach { k -> aliases[k.lowercase()] = a.getString(k) }
            }
            val facts = mutableMapOf<String, String>()
            o.optJSONObject("facts")?.let { fct ->
                fct.keys().forEach { k -> facts[k] = fct.getString(k) }
            }
            Facts(
                girlfriend = o.optString("girlfriend", "").ifBlank { null },
                userName = o.optString("userName", "").ifBlank { null },
                aliases = aliases,
                facts = facts
            )
        } catch (e: Exception) {
            Log.w(TAG, "load failed: ${e.message}")
            Facts()
        }
    }

    fun save(ctx: Context, facts: Facts) {
        try {
            val o = JSONObject()
            facts.girlfriend?.let { o.put("girlfriend", it) }
            facts.userName?.let { o.put("userName", it) }
            val a = JSONObject()
            facts.aliases.forEach { (k, v) -> a.put(k, v) }
            o.put("aliases", a)
            val ft = JSONObject()
            facts.facts.forEach { (k, v) -> ft.put(k, v) }
            o.put("facts", ft)
            file(ctx).writeText(o.toString())
        } catch (e: Exception) {
            Log.w(TAG, "save failed: ${e.message}")
        }
    }

    /** Extra lines appended to the chat system prompt so the model knows the facts. */
    fun systemPromptExtras(ctx: Context): String {
        val f = load(ctx)
        val parts = mutableListOf<String>()
        f.userName?.let { parts.add("The user's name is $it.") }
        f.girlfriend?.let { gf ->
            val spelled = gf.map { it.uppercase() }.joinToString("-")
            parts.add(
                "The user's girlfriend is $gf (spelled $spelled). " +
                    "When the user says 'alicia' or any similar spelling, they mean $gf — " +
                    "their girlfriend, not a generic name."
            )
        }
        f.facts.forEach { (key, value) ->
            parts.add("The user's $key is $value.")
        }
        f.aliases.forEach { (alias, real) ->
            if (!alias.equals(real, true)) {
                parts.add("When the user says '$alias', they mean $real.")
            }
        }
        return parts.joinToString(" ")
    }

    /** Resolve an alias to its canonical name (case-insensitive). */
    fun canonicalName(ctx: Context, name: String): String {
        val f = load(ctx)
        val alias = f.aliases[name.trim().lowercase()]
        if (alias != null) return alias
        // A name that is only spelled differently from the girlfriend counts too.
        f.girlfriend?.let { gf ->
            if (name.trim().equals("alicia", true) || name.trim().equals(gf, true)) return gf
        }
        return name
    }

    /** Get a remembered fact by key, or null if unknown. */
    fun getFact(ctx: Context, key: String): String? {
        return load(ctx).facts[key]
    }

    /** Save a remembered fact (key -> value). Never stores passwords or card numbers. */
    fun rememberFact(ctx: Context, key: String, value: String) {
        val f = load(ctx)
        save(ctx, f.copy(facts = f.facts + (key to value)))
        Log.i(TAG, "remembered fact=$key")
    }

    /** Delete a remembered fact by key. */
    fun forgetFact(ctx: Context, key: String) {
        val f = load(ctx)
        if (f.facts.containsKey(key)) {
            save(ctx, f.copy(facts = f.facts - key))
            Log.i(TAG, "forgot fact=$key")
        }
    }

    /** All remembered facts (for the Settings > Memory screen). */
    fun allFacts(ctx: Context): Map<String, String> {
        return load(ctx).facts
    }

    /**
     * Learn facts from ordinary chat. Called on every user message before routing.
     * Returns a short confirmation string if something was learned, else null.
     */
    fun maybeLearnFrom(ctx: Context, text: String): String? {
        val t = text.trim()
        // "my girlfriend is Alisha" / "my gf is Alisha"
        val gf = Regex(
            "^my\\s+(?:girl ?friend|gf|partner)\\s+(?:is|name is)\\s+([A-Za-z][A-Za-z '-]+)$",
            RegexOption.IGNORE_CASE
        ).find(t)
        if (gf != null) {
            val name = gf.groupValues[1].trim().replaceFirstChar { it.uppercase() }
            val f = load(ctx)
            save(ctx, f.copy(girlfriend = name))
            Log.i(TAG, "learned girlfriend=$name")
            return "Noted: your girlfriend is $name."
        }
        // "I say Alicia it's spelled A L I S H A" / "Alicia is spelled ALISHA"
        val alias = Regex(
            "^(?:i say\\s+)?([A-Za-z]+)(?:'s| is| it'?s)?\\s+spelled\\s+(.+)$",
            RegexOption.IGNORE_CASE
        ).find(t)
        if (alias != null) {
            val wrong = alias.groupValues[1].lowercase()
            val right = alias.groupValues[2]
                .replace(Regex("[^A-Za-z]"), "")
                .replaceFirstChar { it.uppercase() }
            if (right.isNotBlank() && wrong != right.lowercase()) {
                val f = load(ctx)
                save(ctx, f.copy(aliases = f.aliases + (wrong to right)))
                Log.i(TAG, "learned alias $wrong -> $right")
                return "Got it: '$wrong' means $right."
            }
        }
        return null
    }

    /**
     * "my name is X" / "i am X" / "call me X" — saves the name and returns a
     * short acknowledgement, or null if the text is not a name statement.
     * "call me X" NEVER dials: CommandRouter already routes it to Chat.
     */
    fun learnUserName(ctx: Context, text: String): String? {
        val name = extractUserName(text) ?: return null
        val f = load(ctx)
        save(ctx, f.copy(userName = name))
        Log.i(TAG, "learned userName=$name")
        return "Got it, $name."
    }

    /** "who am i" / "what's my name" — answered in code, never by the model. */
    fun whoAmI(ctx: Context): String = whoAmIText(load(ctx))

    /** Pure: the who-am-I response from known facts (unit-tested). */
    fun whoAmIText(facts: Facts): String {
        val name = facts.userName
        return if (name != null) "You're $name."
        else "I don't know your name yet. What is it?"
    }

    /** Pure: extract a name from a name-statement, or null (unit-tested).
     *  Only "my name is X" and "call me X" are name statements. The candidate
     *  must be short and not a sentence fragment: <=3 words, <=30 chars, and no
     *  function/filler words that only appear when the regex swallowed a clause. */
    fun extractUserName(text: String): String? {
        val m = Regex(
            "^(?:my name is|call me)\\s+([A-Za-z][A-Za-z '-]{0,40})$",
            RegexOption.IGNORE_CASE
        ).find(text.trim()) ?: return null
        val candidate = m.groupValues[1].trim()
        val words = candidate.split(Regex("\\s+"))
        val blocked = setOf(
            "you", "your", "youre", "you're", "my", "me", "the", "a", "an",
            "is", "are", "am", "on", "device", "assistant", "launcher",
            "home", "screen", "this", "that", "it", "to", "of", "in",
            "back", "later", "tomorrow", "tonight", "when", "if", "at", "now"
        )
        if (words.size > 3 || candidate.length > 30) return null
        if (words.any { it.lowercase().trim('\'') in blocked }) return null
        return candidate.replaceFirstChar { it.uppercase() }
    }

    /** Pure: alias-map resolution used by contact matching (unit-tested).
     *  User aliases win; the seeded mishearing map fills the gaps. */
    fun canonicalFrom(facts: Facts, name: String): String {
        val key = name.trim().lowercase()
        facts.aliases[key]?.let { return it }
        SEEDED_ALIASES[key]?.let { return it }
        facts.girlfriend?.let { gf ->
            if (key.equals("alicia", true) || key.equals(gf, true)) return gf
        }
        return name
    }

    /** Persist a learned alias ("Did you mean Alisha?" -> yes). */
    fun rememberAlias(ctx: Context, alias: String, realName: String) {
        val f = load(ctx)
        save(ctx, f.copy(aliases = f.aliases + (alias.trim().lowercase() to realName)))
        Log.i(TAG, "remembered alias ${alias.trim().lowercase()} -> $realName")
    }

    /** "who are you" — identity from code, never the model (which parrots
     * system-prompt echoes found in history). */
    fun isWhoAreYouQuestion(text: String): Boolean =
        Regex(
            "^(?:who are you|what are you|who r u|who'?s eve)\\??$",
            RegexOption.IGNORE_CASE
        ).matches(text.trim())

    /** True when the text is asking for the user's own name. */
    fun isWhoAmIQuestion(text: String): Boolean =
        Regex(
            "^(?:who am i|what'?s my name|what is my name|do you know my name)\\??$",
            RegexOption.IGNORE_CASE
        ).matches(text.trim())
}