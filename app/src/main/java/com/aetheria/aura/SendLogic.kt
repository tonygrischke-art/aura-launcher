package com.aetheria.aura

/** Pure SMS-texting logic: name matching, long-message handling, pick parsing.
 *  No Android dependencies — unit-testable (Chat100).
 *
 *  Resolution order: exact contact match -> saved/seeded alias (resolved by the
 *  caller before this runs) -> fuzzy/phonetic (Levenshtein <= 2 on normalized
 *  names). More than one plausible candidate always asks; never guesses.
 */

object SendLogic {

    const val TYPE_HOME = 1
    const val TYPE_MOBILE = 2
    const val TYPE_WORK = 3
    const val TYPE_OTHER = 7
    const val TYPE_MAIN = 12

    sealed class SendResolution {
        /** No candidate within edit distance 2 (and no exact match). */
        object NoMatch : SendResolution()
        /** Single unambiguous contact and a number can be chosen. */
        data class Clear(val name: String, val number: String) : SendResolution()
        /** One clear fuzzy winner; needs a yes/no confirmation before sending. */
        data class DidYouMean(val name: String, val number: String) : SendResolution()
        /** Several plausible names (e.g. Alisha and Alicia). Ask, never guess. */
        data class Ambiguous(val names: List<String>) : SendResolution()
        /** One name, several numbers, none clearly default. Ask which one. */
        data class NeedNumberChoice(val name: String, val options: List<Pair<String, String>>) : SendResolution()
    }

    enum class LongSendReply { SEND, CANCEL, CHANGE, UNKNOWN }

    fun wordCount(text: String): Int =
        text.trim().split(Regex("\\s+")).count { it.isNotBlank() }

    fun isLongMessage(text: String): Boolean = wordCount(text) > 20

    /** "send" / "cancel" / "change it" while a long message is awaiting confirmation. */
    fun parseLongSendReply(text: String): LongSendReply =
        when (text.trim().lowercase()) {
            "send" -> LongSendReply.SEND
            "cancel" -> LongSendReply.CANCEL
            "change", "change it", "change the message", "re-record" -> LongSendReply.CHANGE
            else -> LongSendReply.UNKNOWN
        }

    /** Parse a number-pick reply ("mobile", "work", "2", ...) against the offered options. */
    fun parseNumberPick(text: String, options: List<Pair<String, String>>): String? {
        val t = text.trim().lowercase()
        if (t.isBlank()) return null
        options.firstOrNull { it.second == t }?.let { return it.first }
        val idx = t.toIntOrNull() ?: return null
        return if (idx in 1..options.size) options[idx - 1].first else null
    }

    sealed class BodySplit {
        /** No candidate name matched any leading prefix. */
        object NoSplit : BodySplit()
        /** A leading run of words resolved to a contact name + the remaining body. */
        data class Hit(val name: String, val body: String) : BodySplit()
        /** Several leading-prefix names are plausible — ask, never guess. */
        data class Ambiguous(val names: List<String>) : BodySplit()
    }

    /** Split "<contact words> <body words>" using the contact names.
     *  Tries longest leading prefix first (up to 3 words); an alias match only
     *  counts when it names a DIFFERENT, present contact than the raw prefix.
     *  If an exact prefix and an alias prefix hit different contacts, ask. */
    fun splitContactAndBody(
        names: List<String>,
        words: List<String>,
        seededAliases: Map<String, String>
    ): BodySplit {
        val limit = minOf(3, words.size - 1)
        if (limit < 1) return BodySplit.NoSplit
        for (n in limit downTo 1) {
            val prefix = words.take(n).joinToString(" ")
            val exact = names.firstOrNull { it.equals(prefix, ignoreCase = true) }
            val seeded = seededAliases[prefix.lowercase()]?.let { seededName ->
                names.firstOrNull { it.equals(seededName, ignoreCase = true) }
            }
            if (exact != null && seeded != null && !exact.equals(seeded, true)) {
                return BodySplit.Ambiguous(listOf(exact, seeded).distinct().sorted())
            }
            val best = exact ?: seeded
            if (best != null) {
                return BodySplit.Hit(best, words.drop(n).joinToString(" "))
            }
        }
        return BodySplit.NoSplit
    }

    fun phoneLabel(type: Int): String = when (type) {
        TYPE_MOBILE -> "mobile"
        TYPE_HOME -> "home"
        TYPE_WORK -> "work"
        TYPE_MAIN -> "main"
        else -> "other"
    }

    /** Resolve [who] against contact [candidates] (name, number, phone type).
     *  [aliasTarget] is the seeded/saved alias resolution for the query, when one
     *  exists (caller resolves "alicia" -> "Alisha" before querying contacts).
     *  When both the raw query and the alias resolve to plausible contacts, the
     *  question is asked — never guessed. */
    fun resolveSend(
        candidates: List<Triple<String, String, Int>>,
        who: String,
        aliasTarget: String? = null
    ): SendResolution {
        val q = who.trim()
        if (q.isEmpty()) return SendResolution.NoMatch
        val qNorm = normalize(q)
        if (qNorm.isBlank()) return SendResolution.NoMatch

        // 1) Exact (case-insensitive) match; one distinct name.
        val exact = candidates.filter { it.first.equals(q, ignoreCase = true) }
        val names = exact.map { it.first }.distinct()
        if (aliasTarget != null && !aliasTarget.equals(q, true)) {
            val aliasHits = candidates
                .filter { it.first.equals(aliasTarget, ignoreCase = true) }
                .map { it.first }
                .distinct()
            // The real "Alicia" plus a seeded/saved "alicia" -> "Alisha": ask.
            val plausible = (names + aliasHits).distinct()
            if (plausible.size > 1) return SendResolution.Ambiguous(plausible.sorted())
            if (plausible.size == 1) {
                val name = plausible.first()
                val sameName = candidates.filter { it.first.equals(name, true) }
                val (num, _) = numberChoice(sameName)
                return num?.let { SendResolution.Clear(name, it) }
                    ?: SendResolution.NeedNumberChoice(name, pickNumberOptions(sameName))
            }
        }
        if (names.isNotEmpty()) {
            if (names.size > 1) return SendResolution.Ambiguous(names.sorted())
            val name = exact.first().first
            val (num, _) = numberChoice(exact)
            return num?.let { SendResolution.Clear(name, it) }
                ?: SendResolution.NeedNumberChoice(name, pickNumberOptions(exact))
        }
        if (aliasTarget != null && !aliasTarget.equals(q, true)) {
            val aliasHits = candidates
                .filter { it.first.equals(aliasTarget, ignoreCase = true) }
            if (aliasHits.size == 1) {
                val name = aliasHits.first().first
                val (num, _) = numberChoice(aliasHits)
                return num?.let { SendResolution.Clear(name, it) }
                    ?: SendResolution.NeedNumberChoice(name, pickNumberOptions(aliasHits))
            }
            if (aliasHits.size > 1) {
                val (num, _) = numberChoice(aliasHits)
                return num?.let { SendResolution.DidYouMean(aliasHits.first().first, it) }
                    ?: SendResolution.NeedNumberChoice(aliasHits.first().first, pickNumberOptions(aliasHits))
            }
        }

        // 2) Fuzzy / phonetic (Levenshtein on normalized names, threshold 2).
        val scored = candidates
            .groupBy { normalize(it.first) }
            .mapNotNull { (norm, group) ->
                if (norm.isBlank()) return@mapNotNull null
                val d = levenshtein(qNorm, norm)
                if (d <= 2) Scored(group.first().first, d, group) else null
            }
            .sortedBy { it.distance }
        if (scored.isEmpty()) return SendResolution.NoMatch
        val best = scored.first()
        val clear = scored.size == 1 || scored[1].distance - best.distance >= 2
        if (!clear) return SendResolution.Ambiguous(scored.take(3).map { it.name })
        // One clear fuzzy winner: still ask for confirmation before sending.
        val (num, _) = numberChoice(best.numbers)
        return if (num != null) SendResolution.DidYouMean(best.name, num)
        else SendResolution.NeedNumberChoice(best.name, pickNumberOptions(best.numbers))
    }

    private data class Scored(val name: String, val distance: Int, val numbers: List<Triple<String, String, Int>>)

    fun normalize(s: String): String = s.lowercase().replace(Regex("[^a-z0-9]"), "")

    /** Pick the best number for one name: mobile > single > main; ambiguous => ask. */
    private fun numberChoice(sameName: List<Triple<String, String, Int>>): Pair<String?, List<Pair<String, String>>> {
        if (sameName.size == 1) {
            return sameName.first().second to listOf(sameName.first().second to phoneLabel(sameName.first().third))
        }
        val mobiles = sameName.filter { it.third == TYPE_MOBILE }
        if (mobiles.isNotEmpty()) {
            return mobiles.first().second to pickNumberOptions(sameName)
        }
        val mains = sameName.filter { it.third == TYPE_MAIN }
        if (mains.size == 1) return mains.first().second to pickNumberOptions(sameName)
        return null to pickNumberOptions(sameName)
    }

    fun pickNumberOptions(sameName: List<Triple<String, String, Int>>): List<Pair<String, String>> =
        sameName.map { it.second to phoneLabel(it.third) }.distinct()

    fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]
            dp[0] = i
            for (j in 1..b.length) {
                val tmp = dp[j]
                dp[j] = minOf(
                    dp[j] + 1,
                    dp[j - 1] + 1,
                    prev + if (a[i - 1] == b[j - 1]) 0 else 1
                )
                prev = tmp
            }
        }
        return dp[b.length]
    }
}
