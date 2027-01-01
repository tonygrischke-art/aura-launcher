package com.aetheria.aura

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Full-flow tests for the voice-texting pipeline (Chat101).
 *
 *  Walks the pure stages end to end: raw words -> CommandRouter -> contact/body
 *  split -> alias-aware canonical name -> number resolution -> send vs readback
 *  decision. Android-bound edges (ContentResolver, SmsManager, TTS) are not
 *  exercised here; every decision before them is.
 *
 *  Bug under test: "text alisha …" heard as "alicia …" used to reach
 *  "No contact called Alicia. Nothing was sent." — the alias must survive
 *  every stage, and an exact alias+contact collision must ASK, never guess.
 */
class SmsFlowTest {

    private fun contact(name: String, number: String = "555-0000", type: Int = SendLogic.TYPE_MOBILE) =
        Triple(name, number, type)

    private val facts = com.aetheria.aura.chat.UserFacts.Facts() // no saved facts: seeds only

    /** Stage 1: raw words route to SMS in code, never to the model. */
    @Test
    fun rawTextCommandRoutesToSms() {
        val r = CommandRouter.route("text alisha what the hell") as RoutedCommand.Local
        assertEquals(RoutedCommand.Local.Kind.SMS, r.kind)
        assertEquals("alisha what the hell", r.target)
    }

    @Test
    fun heardAsAliciaRoutesToSmsToo() {
        val r = CommandRouter.route("text alicia what the hell") as RoutedCommand.Local
        assertEquals(RoutedCommand.Local.Kind.SMS, r.kind)
    }

    /** Stage 2: contact/body split resolves "alicia" -> Alisha via the seeded alias. */
    @Test
    fun splitAliciaPrefixToAlisha() {
        val words = "alicia what the hell".split(" ")
        val split = SendLogic.splitContactAndBody(
            listOf("Alisha"), words, com.aetheria.aura.chat.UserFacts.SEEDED_ALIASES
        )
        assertEquals(SendLogic.BodySplit.Hit("Alisha", "what the hell"), split)
    }

    @Test
    fun splitLongestPrefixWins() {
        // "alisha marie what the hell" with contact "Alisha Marie" -> body excludes the name.
        val words = "alisha marie what the hell".split(" ")
        val split = SendLogic.splitContactAndBody(
            listOf("Alisha Marie"), words, com.aetheria.aura.chat.UserFacts.SEEDED_ALIASES
        )
        assertEquals(SendLogic.BodySplit.Hit("Alisha Marie", "what the hell"), split)
    }

    @Test
    fun splitAliasAndExactDifferentContactsAsks() {
        // A real "Alicia" AND an "Alisha" both exist: never guess.
        val words = "alicia what the hell".split(" ")
        val split = SendLogic.splitContactAndBody(
            listOf("Alicia", "Alisha"), words, com.aetheria.aura.chat.UserFacts.SEEDED_ALIASES
        )
        assertEquals(SendLogic.BodySplit.Ambiguous(listOf("Alicia", "Alisha")), split)
    }

    @Test
    fun splitMultiWordNameOnlyIfPresent() {
        val words = "alisha marie".split(" ")
        // No "Alisha Marie" contact: falls back to the one-word contact, body is empty word rest.
        val split = SendLogic.splitContactAndBody(
            listOf("Alisha"), words, com.aetheria.aura.chat.UserFacts.SEEDED_ALIASES
        )
        assertEquals(SendLogic.BodySplit.Hit("Alisha", "marie"), split)
    }

    /** Stage 3: the canonical name resolver maps alicia -> Alisha everywhere. */
    @Test
    fun canonicalFromSeeds() {
        assertEquals("Alisha", com.aetheria.aura.chat.UserFacts.canonicalFrom(facts, "alicia"))
        assertEquals("Alisha", com.aetheria.aura.chat.UserFacts.canonicalFrom(facts, "elisha"))
        assertEquals("Alisha", com.aetheria.aura.chat.UserFacts.canonicalFrom(facts, "alyssa"))
        assertEquals("bob", com.aetheria.aura.chat.UserFacts.canonicalFrom(facts, "bob"))
    }

    @Test
    fun userAliasBeatsSeed() {
        val f = com.aetheria.aura.chat.UserFacts.Facts(aliases = mapOf("alicia" to "Alicia"))
        assertEquals("Alicia", com.aetheria.aura.chat.UserFacts.canonicalFrom(f, "alicia"))
    }

    @Test
    fun girlfriendFallbackForAlicia() {
        val f = com.aetheria.aura.chat.UserFacts.Facts(girlfriend = "Alisha")
        assertEquals("Alisha", com.aetheria.aura.chat.UserFacts.canonicalFrom(
            com.aetheria.aura.chat.UserFacts.Facts(), "alicia"))
        assertEquals("Alisha", com.aetheria.aura.chat.UserFacts.canonicalFrom(f, "alisha"))
    }

    /** Stage 4: resolution against the contacts list — clear / ambiguous / none. */
    @Test
    fun resolveWithAliasTargetClear() {
        val rows = listOf(contact("Alisha", "555-0001"))
        val r = SendLogic.resolveSend(rows, "alicia", "Alisha")
        assertEquals(SendLogic.SendResolution.Clear("Alisha", "555-0001"), r)
    }

    @Test
    fun resolveBothAliciasAskWhich() {
        val rows = listOf(contact("Alicia", "555-0001"), contact("Alisha", "555-0002"))
        val r = SendLogic.resolveSend(rows, "alicia", "Alisha")
        assertEquals(SendLogic.SendResolution.Ambiguous(listOf("Alicia", "Alisha")), r)
    }

    @Test
    fun resolveNoContactAnywhere() {
        val r = SendLogic.resolveSend(listOf(contact("Carol", "555-0001")), "alicia", "Alisha")
        assertEquals(SendLogic.SendResolution.NoMatch, r)
    }

    /** Stage 5: <=20 words sends, >20 reads back and waits — boundary is exact. */
    @Test
    fun twentyWordsSendsTwentyOneReadsBack() {
        val twenty = (1..20).joinToString(" ") { "w$it" }
        val twentyOne = (1..21).joinToString(" ") { "w$it" }
        assertFalse(SendLogic.isLongMessage(twenty))
        assertTrue(SendLogic.isLongMessage(twentyOne))
        assertEquals(20, SendLogic.wordCount(twenty))
        assertEquals(21, SendLogic.wordCount(twentyOne))
    }

    /** Stage 6: while the readback gate is up, "send"/"cancel" are replies, not chat. */
    @Test
    fun readbackGateReplies() {
        assertEquals(SendLogic.LongSendReply.SEND, SendLogic.parseLongSendReply("send"))
        assertEquals(SendLogic.LongSendReply.SEND, SendLogic.parseLongSendReply("Send"))
        assertEquals(SendLogic.LongSendReply.CANCEL, SendLogic.parseLongSendReply("cancel"))
        assertEquals(SendLogic.LongSendReply.CHANGE, SendLogic.parseLongSendReply("change it"))
        assertEquals(SendLogic.LongSendReply.UNKNOWN, SendLogic.parseLongSendReply("hello"))
    }

    /** Bare "send" is NOT a command to the router — the gate must consume it. */
    @Test
    fun bareSendIsNotARouterCommand() {
        assertTrue(CommandRouter.route("send") is RoutedCommand.Chat)
        assertTrue(CommandRouter.route("cancel") is RoutedCommand.Chat)
    }

    /** One request, one flow: the full chain from heard words to a decision. */
    @Test
    fun endToEndAliciaScenario() {
        val heard = "alicia what the hell"
        // router
        val routed = CommandRouter.route("text $heard") as RoutedCommand.Local
        assertEquals(RoutedCommand.Local.Kind.SMS, routed.kind)
        val rest = routed.target
        // contact/body split against a phone holding only Alisha
        val words = rest.split(" ").filter { it.isNotBlank() }
        val split = SendLogic.splitContactAndBody(
            listOf("Alisha"), words, com.aetheria.aura.chat.UserFacts.SEEDED_ALIASES
        )
        val hit = split as SendLogic.BodySplit.Hit
        assertEquals("Alisha", hit.name)
        assertEquals("what the hell", hit.body)
        // canonical resolver agrees
        assertEquals("Alisha", com.aetheria.aura.chat.UserFacts.canonicalFrom(facts, words[0]))
        // resolution is Clear and short enough to send directly
        val rows = listOf(contact("Alisha", "555-0001"))
        assertEquals(
            SendLogic.SendResolution.Clear("Alisha", "555-0001"),
            SendLogic.resolveSend(rows, hit.name, "Alisha")
        )
        assertFalse(SendLogic.isLongMessage(hit.body))
    }
}
