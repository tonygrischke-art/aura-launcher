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

    @Test fun `parseFromModelText "hi" -> plain chat (Unknown)`() {
        val result = AuraAction.parseFromModelText("hi")
        assertTrue("should be Unknown for plain text", result == AuraAction.Unknown)
    }

    @Test fun `parseFromModelText "call me Tony" -> plain chat (Unknown)`() {
        val result = AuraAction.parseFromModelText("call me Tony")
        assertTrue("should be Unknown for prose", result == AuraAction.Unknown)
    }

    @Test fun `parseFromModelText "who am I" -> plain chat (Unknown)`() {
        val result = AuraAction.parseFromModelText("who am I")
        assertTrue("should be Unknown for prose", result == AuraAction.Unknown)
    }

    @Test fun `parseFromModelText "open YouTube" -> open_app`() {
        val result = AuraAction.parseFromModelText("{"action":"open_app","args":{"target":"YouTube"}}")
        assertTrue("should be OpenApp", result is AuraAction.OpenApp)
        assertEquals("YouTube", (result as AuraAction.OpenApp).target)
    }

    @Test fun `parseFromModelText "call Alisha" -> call`() {
        val result = AuraAction.parseFromModelText("{"action":"call","args":{"phone":"+123****7890"}}")
        assertTrue("should be Call", result is AuraAction.Call)
        assertEquals("+123****7890", (result as AuraAction.Call).phoneNumber)
    }

    @Test fun `parseFromModelText "text Alisha hello" -> send_sms`() {
        val result = AuraAction.parseFromModelText("{"action":"send_sms","args":{"phone":"+123****7890","message":"hello"}}")
        assertTrue("should be SendSms", result is AuraAction.SendSms)
        assertEquals("+123****7890", (result as AuraAction.SendSms).phoneNumber)
    }

    @Test fun `parseFromModelText "say Hi" -> say`() {
        val result = AuraAction.parseFromModelText("{"action":"say","args":{"text":"Hi"}}")
        assertTrue("should be Say", result is AuraAction.Say)
        assertEquals("Hi", (result as AuraAction.Say).text)
    }
