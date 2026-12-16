package com.aetheria.aura

import com.aetheria.aura.geniex.ChatFormatter
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Pure-function tests for the Chat19 reply post-processing:
 * think blocks are stripped, markdown is flattened to plain text,
 * and token estimation is stable.
 */
class ChatFormatterTest {

    // Tags built by concatenation so the literals survive any editor.
    private val tOpen = "<" + "think" + ">"
    private val tClose = "</" + "think" + ">"
    private fun think(body: String) = "$tOpen$body$tClose"

    // ---------------- estimateTokens ----------------

    @Test
    fun estimateTokens_roundsUpCharsOverFour() {
        assertEquals(1, ChatFormatter.estimateTokens("abcd"))
        assertEquals(1, ChatFormatter.estimateTokens("abc"))
        assertEquals(3, ChatFormatter.estimateTokens("123456789"))
        assertEquals(0, ChatFormatter.estimateTokens(""))
    }

    // ---------------- stripThinking ----------------

    @Test
    fun stripThinking_removesClosedBlock() {
        val raw = think("The answer is 42.")
        assertEquals("", ChatFormatter.stripThinking(raw))
    }

    @Test
    fun stripThinking_keepsTextBeforeBlock() {
        val raw = "Hello there!\n" + think("quiet")
        assertEquals("Hello there!", ChatFormatter.stripThinking(raw))
    }

    @Test
    fun stripThinking_dropsUnclosedTrailingBlock() {
        // Truncated generation: think opened but never closed — drop it all.
        val raw = "Visible answer.$tOpen and a dangling"
        assertEquals("Visible answer.", ChatFormatter.stripThinking(raw))
    }

    @Test
    fun stripThinking_multipleBlocks() {
        val raw = think("one") + "Two" + think("three")
        assertEquals("Two", ChatFormatter.stripThinking(raw))
    }

    @Test
    fun stripThinking_emptyInput() {
        assertEquals("", ChatFormatter.stripThinking(""))
    }

    // ---------------- stripMarkdown ----------------

    @Test
    fun stripMarkdown_flattensHeadingsAndBold() {
        assertEquals(
            "Title here\nbody text",
            ChatFormatter.stripMarkdown("## Title here\n**body text**")
        )
    }

    @Test
    fun stripMarkdown_dropsCodeFences() {
        assertEquals(
            "code:\nval x = 1\nplain",
            ChatFormatter.stripMarkdown("code:\n```kotlin\nval x = 1\n```\nplain")
        )
    }

    @Test
    fun stripMarkdown_flattensBullets() {
        assertEquals("first\nsecond", ChatFormatter.stripMarkdown("- first\n- second"))
    }

    @Test
    fun stripMarkdown_keepsLinkLabelsDropsUrl() {
        assertEquals(
            "see the docs",
            ChatFormatter.stripMarkdown("see [the docs](https://example.com)")
        )
    }

    @Test
    fun stripMarkdown_removesInlineCodeAndQuote() {
        assertEquals(
            "the run() method works",
            ChatFormatter.stripMarkdown("> the `run()` method works")
        )
    }

    @Test
    fun stripMarkdown_dropsHorizontalRule() {
        assertEquals("above\nbelow", ChatFormatter.stripMarkdown("above\n---\nbelow"))
    }

    @Test
    fun stripMarkdown_emptyInput() {
        assertEquals("", ChatFormatter.stripMarkdown(""))
    }

    // ---------------- combined (as used by the engine) ----------------

    @Test
    fun combined_thinkThenMarkdownAnswer() {
        val raw = think("The user wants a short answer.") +
            "## Gravity\nIt **pulls** things down."
        assertEquals(
            "Gravity\nIt pulls things down.",
            ChatFormatter.stripMarkdown(ChatFormatter.stripThinking(raw))
        )
    }
}