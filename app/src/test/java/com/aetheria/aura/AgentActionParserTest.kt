package com.aetheria.aura

import org.junit.Test
import org.junit.Assert.*

import com.aetheria.aura.actions.AuraAction

/** Tests for AgentAction JSON parsing. */
class AgentActionParserTest {

    @Test fun `parse clean JSON open_app`() {
        val result = AuraAction.parse("{\"action\":\"open_app\",\"args\":{\"target\":\"Calculator\"}}")
        assertTrue("should be OpenApp", result is AuraAction.OpenApp)
        assertEquals("Calculator", (result as AuraAction.OpenApp).target)
    }

    @Test fun `parse clean JSON open_url`() {
        val result = AuraAction.parse("{\"action\":\"open_url\",\"args\":{\"url\":\"https://example.com\"}}")
        assertTrue("should be OpenUrl", result is AuraAction.OpenUrl)
        assertEquals("https://example.com", (result as AuraAction.OpenUrl).url)
    }

    @Test fun `parse clean JSON call`() {
        val result = AuraAction.parse("{\"action\":\"call\",\"args\":{\"phone\":\"+123****7890\"}}")
        assertTrue("should be Call", result is AuraAction.Call)
        assertEquals("+123****7890", (result as AuraAction.Call).phoneNumber)
    }

    @Test fun `parse clean JSON send_sms`() {
        val result = AuraAction.parse("{\"action\":\"send_sms\",\"args\":{\"phone\":\"+123****7890\",\"message\":\"Hello\"}}")
        assertTrue("should be SendSms", result is AuraAction.SendSms)
        assertEquals("+123****7890", (result as AuraAction.SendSms).phoneNumber)
    }

    @Test fun `parse clean JSON say`() {
        val result = AuraAction.parse("{\"action\":\"say\",\"args\":{\"text\":\"Hello world\"}}")
        assertTrue("should be Say", result is AuraAction.Say)
        assertEquals("Hello world", (result as AuraAction.Say).text)
    }

    @Test fun `parse clean JSON unknown`() {
        val result = AuraAction.parse("{\"action\":\"unknown\",\"args\":{}}")
        assertTrue("should be Unknown", result is AuraAction.Unknown)
    }

    @Test fun `parseFromModelText clean JSON`() {
        val result = AuraAction.parseFromModelText("{\"action\":\"open_app\",\"args\":{\"target\":\"Browser\"}}")
        assertTrue("should be OpenApp", result is AuraAction.OpenApp)
    }

    @Test fun `parseFromModelText prose around JSON`() {
        val result = AuraAction.parseFromModelText("Here is the command: {\"action\":\"open_app\",\"args\":{\"target\":\"Calculator\"}} and nothing else")
        assertTrue("should extract OpenApp", result is AuraAction.OpenApp)
    }

    @Test fun `parseFromModelText fenced JSON`() {
        val result = AuraAction.parseFromModelText("```\n{\"action\":\"say\",\"args\":{\"text\":\"Hi\"}}\n```")
        assertTrue("should extract Say", result is AuraAction.Say)
    }

    @Test fun `parseFromModelText garbage`() {
        val result = AuraAction.parseFromModelText("this is all garbage { bad json ")
        assertTrue("should be Unknown for garbage", result == AuraAction.Unknown)
    }

    @Test fun `parseFromModelText missing args`() {
        val result = AuraAction.parseFromModelText("{\"action\":\"open_app\"}")
        assertTrue("should be Unknown missing args", result == AuraAction.Unknown)
    }
}
