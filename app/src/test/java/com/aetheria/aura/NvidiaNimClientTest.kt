package com.aetheria.aura

import org.junit.Test
import org.junit.Assert.*
import org.json.JSONObject
import com.aetheria.aura.actions.AuraAction

class NvidiaNimClientTest {

    @Test
    fun `parseChatCompletion on valid JSON returns content`() {
        val json = """{
            "id": "chatcmpl-123",
            "object": "chat.completion",
            "created": 1234567890,
            "choices": [
                {
                    "index": 0,
                    "message": {
                        "role": "assistant",
                        "content": "Hello, world!"
                    },
                    "finish_reason": "stop"
                }
            ],
            "usage": {
                "prompt_tokens": 10,
                "completion_tokens": 20,
                "total_tokens": 30
            }
        }""".trim()

        val result = NvidiaNimClient.parseChatCompletion(json)
        assertNotNull("should return content", result)
        assertEquals("Hello, world!", result)
    }

    @Test
    fun `parseChatCompletion on garbage returns null`() {
        val result = NvidiaNimClient.parseChatCompletion("this is not json at all")
        assertNull("should return null on garbage", result)

        val result2 = NvidiaNimClient.parseChatCompletion("")
        assertNull("should return null on empty", result2)
    }

    @Test
    fun `parseFromModelText on action open app returns OpenApp`() {
        val content = """{"action":"open_app","args":{"target":"Chrome"}}"""
        val result = AuraAction.parseFromModelText(content)
        assertTrue("should be OpenApp", result is AuraAction.OpenApp)
        assertEquals("Chrome", (result as AuraAction.OpenApp).target)
    }
}