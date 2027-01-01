package com.aetheria.aura

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unit tests for the voice-texting pipeline (Chat100).
 *
 *  Alias seeding: "alicia" -> "Alisha" (and "elisha"/"alyssa"), resolved before
 *  the contact list is queried, so the canonical name reaches resolveSend. */
class SmsSendTest {

    private fun contact(name: String, number: String = "555-0000", type: Int = SendLogic.TYPE_MOBILE) =
        Triple(name, number, type)

    @Test
    fun seededAliasResolvesToAlisha() {
        val canonical =
            com.aetheria.aura.chat.UserFacts.canonicalFrom(com.aetheria.aura.chat.UserFacts.Facts(), "alicia")
        assertEquals("Alisha", canonical)
        val r = SendLogic.resolveSend(listOf(contact("Alisha", "555-0001")), "alicia", canonical)
        assertEquals(SendLogic.SendResolution.Clear("Alisha", "555-0001"), r)
    }

    @Test
    fun elishaAndAlyssaResolveToAlisha() {
        assertEquals(
            "Alisha",
            com.aetheria.aura.chat.UserFacts.canonicalFrom(com.aetheria.aura.chat.UserFacts.Facts(), "elisha")
        )
        assertEquals(
            "Alisha",
            com.aetheria.aura.chat.UserFacts.canonicalFrom(com.aetheria.aura.chat.UserFacts.Facts(), "alyssa")
        )
    }

    @Test
    fun twoPlausibleContactsAskWhich() {
        // Including a real "Alicia" — never guess.
        val r = SendLogic.resolveSend(
            listOf(contact("Alicia", "555-0001"), contact("Alisha", "555-0002")),
            "alicia",
            "Alisha"
        )
        assertTrue(r is SendLogic.SendResolution.Ambiguous)
        assertEquals(listOf("Alicia", "Alisha"), (r as SendLogic.SendResolution.Ambiguous).names)
    }

    @Test
    fun exactMatchNeedsNoConfirmation() {
        val r = SendLogic.resolveSend(listOf(contact("Alisha", "555-0007")), "alisha")
        assertEquals(SendLogic.SendResolution.Clear("Alisha", "555-0007"), r)
    }

    @Test
    fun exactMatchWinsWhenNoAliasElsewhere() {
        val r = SendLogic.resolveSend(listOf(contact("Alicia", "555-0008")), "alicia", null)
        assertEquals(SendLogic.SendResolution.Clear("Alicia", "555-0008"), r)
    }

    @Test
    fun noMatchAsksNothing() {
        val r = SendLogic.resolveSend(listOf(contact("Bob Smith")), "alicia")
        assertEquals(SendLogic.SendResolution.NoMatch, r)
    }

    @Test
    fun fuzzyClearWinnerNeedsConfirmation() {
        val r = SendLogic.resolveSend(listOf(contact("Alisha", "555-0009")), "alisa")
        assertEquals(SendLogic.SendResolution.DidYouMean("Alisha", "555-0009"), r)
    }

    @Test
    fun twentyWordsIsNotLongAndTwentyOneIs() {
        val twenty = (1..20).joinToString(" ") { "word$it" }
        val twentyOne = (1..21).joinToString(" ") { "word$it" }
        assertFalse(SendLogic.isLongMessage(twenty))
        assertTrue(SendLogic.isLongMessage(twentyOne))
    }

    @Test
    fun cancelReplyDiscards() {
        assertEquals(SendLogic.LongSendReply.CANCEL, SendLogic.parseLongSendReply("cancel"))
        assertEquals(SendLogic.LongSendReply.CANCEL, SendLogic.parseLongSendReply("Cancel"))
    }

    @Test
    fun sendReplyConfirms() {
        assertEquals(SendLogic.LongSendReply.SEND, SendLogic.parseLongSendReply("send"))
        assertEquals(SendLogic.LongSendReply.CHANGE, SendLogic.parseLongSendReply("change it"))
        assertEquals(SendLogic.LongSendReply.UNKNOWN, SendLogic.parseLongSendReply("maybe"))
    }

    @Test
    fun multipleNumbersPreferMobile() {
        val r = SendLogic.resolveSend(
            listOf(
                contact("Alisha", "555-0001", SendLogic.TYPE_HOME),
                contact("Alisha", "555-0002", SendLogic.TYPE_MOBILE)
            ),
            "alisha"
        )
        assertEquals(SendLogic.SendResolution.Clear("Alisha", "555-0002"), r)
    }

    @Test
    fun multipleNumbersNoMobileAsks() {
        val r = SendLogic.resolveSend(
            listOf(
                contact("Alisha", "555-0001", SendLogic.TYPE_HOME),
                contact("Alisha", "555-0003", SendLogic.TYPE_WORK)
            ),
            "alisha"
        )
        assertTrue(r is SendLogic.SendResolution.NeedNumberChoice)
        val options = (r as SendLogic.SendResolution.NeedNumberChoice).options
        assertEquals(listOf("555-0001" to "home", "555-0003" to "work"), options)
    }

    @Test
    fun parseNumberPickByWordAndIndex() {
        val options = listOf("555-0001" to "home", "555-0003" to "work")
        assertEquals("555-0003", SendLogic.parseNumberPick("work", options))
        assertEquals("555-0001", SendLogic.parseNumberPick("1", options))
        assertEquals(null, SendLogic.parseNumberPick("pager", options))
    }
}
