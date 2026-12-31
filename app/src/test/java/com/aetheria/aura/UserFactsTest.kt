package com.aetheria.aura

import com.aetheria.aura.chat.UserFacts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Chat23: name facts in code — extraction, who-am-I answers, alias resolution.
 * Pure functions only (no Context): these run on the JVM.
 */
class UserFactsTest {

    private fun facts(
        name: String? = null,
        gf: String? = null,
        aliases: Map<String, String> = emptyMap()
    ) = UserFacts.Facts(girlfriend = gf, userName = name, aliases = aliases)

    @Test
    fun learnNameVariants() {
        assertEquals("Tony", UserFacts.extractUserName("my name is Tony"))
        assertEquals("Tony", UserFacts.extractUserName("call me Tony"))
        assertEquals("Alisha", UserFacts.extractUserName("my name is alisha"))
    }

    @Test
    fun sentenceFragmentsSaveNothing() {
        assertNull(UserFacts.extractUserName("i'm tired"))
        assertNull(UserFacts.extractUserName("i am Tony"))
        assertNull(UserFacts.extractUserName("i'm Tony"))
        assertNull(UserFacts.extractUserName("call me tomorrow"))
        assertNull(UserFacts.extractUserName("call me an ambulance"))
        assertNull(
            UserFacts.extractUserName(
                "i'm Anthony you're my on device assistant home screen launcher"
            )
        )
        assertNull(UserFacts.extractUserName("call me back"))
        assertNull(UserFacts.extractUserName("call me later"))
        assertNull(UserFacts.extractUserName("my name is Tony the Great Dane of the internet"))
        assertNull(UserFacts.extractUserName("call me now"))
    }

    @Test
    fun nonNameStatementsReturnNull() {
        assertNull(UserFacts.extractUserName("hi"))
        assertNull(UserFacts.extractUserName("call Tony"))
        assertNull(UserFacts.extractUserName("text Alice"))
        assertNull(UserFacts.extractUserName("open camera"))
    }

    @Test
    fun whoAmIAnswersFromSavedName() {
        assertEquals("You're Tony.", UserFacts.whoAmIText(facts(name = "Tony")))
        assertEquals(
            "I don't know your name yet. What is it?",
            UserFacts.whoAmIText(facts())
        )
    }

    @Test
    fun whoAmIQuestionDetection() {
        assertTrue(UserFacts.isWhoAmIQuestion("who am i"))
        assertTrue(UserFacts.isWhoAmIQuestion("who am i?"))
        assertTrue(UserFacts.isWhoAmIQuestion("what's my name"))
        assertTrue(UserFacts.isWhoAmIQuestion("what is my name"))
        assertFalse(UserFacts.isWhoAmIQuestion("who are you"))
        assertFalse(UserFacts.isWhoAmIQuestion("what is gravity"))
    }

    @Test
    fun aliasResolutionForContactMatching() {
        val f = facts(gf = "Alisha", aliases = mapOf("alicia" to "Alisha"))
        assertEquals("Alisha", UserFacts.canonicalFrom(f, "alicia"))
        assertEquals("Alisha", UserFacts.canonicalFrom(f, "Alicia"))
        assertEquals("Alisha", UserFacts.canonicalFrom(f, "ALICIA"))
        assertEquals("Bob", UserFacts.canonicalFrom(f, "Bob"))
    }

    @Test
    fun girlfriendFallbackEvenWithoutAliasEntry() {
        val f = facts(gf = "Alisha")
        assertEquals("Alisha", UserFacts.canonicalFrom(f, "alicia"))
        assertEquals("Alisha", UserFacts.canonicalFrom(f, "Alisha"))
    }
}
