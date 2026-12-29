package com.aetheria.aura

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test

/** Unit tests for contact resolution logic (Chat81).
 *
 * These are pure Kotlin tests — no Android dependencies needed.
 * They verify that contact name matching uses exact match first,
 * only falls back to fuzzy matching with confirmation, and never
 * silently matches a substring like "Alisha" inside "Dina Alisha's Mon".
 */
class ContactResolutionTest {

    private fun contact(name: String, number: String = "555-0000", type: Int = 2): Triple<String, String, Int> =
        Triple(name, number, type)

    @Test
    fun exactMatchWinsOverSubstring() {
        // "Alisha" should match exact "Alisha", not "Dina Alisha's Mon"
        val candidates = listOf(
            contact("Dina Alisha's Mon", "555-0001"),
            contact("Alisha", "555-0002")
        )
        val result = Commands.resolveContact(candidates, "Alisha")
        assertNotNull(result)
        val found = result!!
        assertEquals("Alisha", found.first)
        assertEquals("555-0002", found.second)
    }

    @Test
    fun noExactMatchReturnsNull() {
        // No contact named exactly "Alisha" — only partial matches
        val candidates = listOf(
            contact("Dina Alisha's Mon", "555-0001"),
            contact("Bob Smith", "555-0002")
        )
        val result = Commands.resolveContact(candidates, "Alisha")
        assertNull(result)
    }

    @Test
    fun multipleExactMatchesReturnsNull() {
        // Two contacts named "Alisha" — caller must disambiguate
        val candidates = listOf(
            contact("Alisha", "555-0001"),
            contact("Alisha", "555-0002")
        )
        val result = Commands.resolveContact(candidates, "Alisha")
        assertNull(result)
    }

    @Test
    fun fuzzyMatchCloseEnough() {
        // "Alisa" is one character off from "Alisha"
        val candidates = listOf(
            contact("Alisha", "555-0001"),
            contact("Bob Smith", "555-0002")
        )
        val result = Commands.fuzzyMatch(candidates, "Alisa")
        assertNotNull(result)
        assertEquals("Alisha", result!!.first)
    }

    @Test
    fun fuzzyMatchTooCloseToCall() {
        // "Alisa" is closer to "Alisha" (distance 1) than to "Alisa Jones" (distance 7)
        val candidates = listOf(
            contact("Alisha", "555-0001"),
            contact("Alisa Jones", "555-0002")
        )
        val result = Commands.fuzzyMatch(candidates, "Alisa")
        assertNotNull(result)
        assertEquals("Alisha", result!!.first)
    }

    @Test
    fun fuzzyMatchNoCloseEnough() {
        val candidates = listOf(
            contact("Bob Smith", "555-0001"),
            contact("Carol Jones", "555-0002")
        )
        // "Alisha" is far from both
        val result = Commands.fuzzyMatch(candidates, "Alisha")
        assertNull(result)
    }

    @Test
    fun emptyCandidatesReturnsNull() {
        val result = Commands.resolveContact(emptyList(), "Alisha")
        assertNull(result)
        val fuzzy = Commands.fuzzyMatch(emptyList(), "Alisha")
        assertNull(fuzzy)
    }

    @Test
    fun levenshteinBasic() {
        // Access via fuzzyMatch since levenshtein is private
        // "kitten" -> "sitting" = 3 edits, > 2, so fuzzyMatch returns null
        val candidates = listOf(contact("sitting", "555-0001"))
        val result = Commands.fuzzyMatch(candidates, "kitten")
        assertNull(result)
        // "sittin" -> "sitting" = 1 edit, should match
        val result2 = Commands.fuzzyMatch(listOf(contact("sitting", "555-0001")), "sittin")
        assertNotNull(result2)
        assertEquals("sitting", result2!!.first)
    }
}
