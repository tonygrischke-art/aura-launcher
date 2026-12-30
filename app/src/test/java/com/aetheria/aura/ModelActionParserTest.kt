package com.aetheria.aura

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.aetheria.aura.actions.AgentAction
import com.aetheria.aura.chat.ModelActionParser

class ModelActionParserTest {

    @Test fun `parse known JSON action`() {
        val result = ModelActionParser.parse("{\"action\":\"go home\"}")
        assertTrue("should be Home", result === AgentAction.Home)
    }

    @Test fun `parse press back action`() {
        val result = ModelActionParser.parse("{\"action\":\"press back\"}")
        assertTrue("should be Back", result === AgentAction.Back)
    }

    @Test fun `parse scroll down with steps`() {
        val result = ModelActionParser.parse("{\"action\":\"scroll down\",\"args\":{\"steps\":3}}")
        assertTrue("should be Scroll", result is AgentAction.Scroll)
        val scroll = result as AgentAction.Scroll
        assertEquals("down", scroll.direction)
        assertEquals(3, scroll.steps)
    }

    @Test fun `parse say action`() {
        val result = ModelActionParser.parse("{\"action\":\"say\",\"args\":{\"text\":\"Hello world\"}}")
        assertTrue("should be Say", result is AgentAction.Say)
        assertEquals("Hello world", (result as AgentAction.Say).text)
    }

    @Test fun `parse prose around JSON`() {
        val result = ModelActionParser.parse("Okay, going home. {\"action\":\"go home\"}")
        assertTrue("should extract Home from prose", result === AgentAction.Home)
    }

    @Test fun `parse fenced JSON`() {
        val result = ModelActionParser.parse("```json\n{\"action\":\"scroll up\"}\n```")
        assertTrue("should extract Scroll up from fences", result is AgentAction.Scroll)
        assertEquals("up", (result as AgentAction.Scroll).direction)
    }

    @Test fun `parse unknown action returns null`() {
        val result = ModelActionParser.parse("{\"action\":\"fly_to_mars\"}")
        assertNull("unknown action should be null", result)
    }

    @Test fun `parse garbage returns null`() {
        val result = ModelActionParser.parse("this is all garbage { bad json ")
        assertNull("garbage should be null", result)
    }

    @Test fun `parse plain chat returns null`() {
        val result = ModelActionParser.parse("Hi there!")
        assertNull("plain chat should be null", result)
    }

    @Test fun `sanitize say shows only text`() {
        val out = ModelActionParser.sanitize(
            "{\"action\":\"say\",\"args\":{\"text\":\"Hi there!\"}}", "Hi there!", false)
        assertEquals("Hi there!", out)
    }

    @Test fun `sanitize unknown action shows error`() {
        val out = ModelActionParser.sanitize(
            "{\"action\":\"fly_to_mars\"}", "{\"action\":\"fly_to_mars\"}", false)
        assertTrue("should contain error", out.contains("I don't know how to do that"))
    }

    @Test fun `sanitize error reply shows retry hint`() {
        val out = ModelActionParser.sanitize(
            "model error", "model error", true)
        assertTrue("should contain retry hint", out.contains("say 'retry'"))
    }

    @Test fun `sanitize unhandled recognized action shows error`() {
        val out = ModelActionParser.sanitize(
            "{\"action\":\"go home\"}", "{\"action\":\"go home\"}", false)
        assertTrue("should contain error", out.contains("I couldn't run that action"))
    }
}
