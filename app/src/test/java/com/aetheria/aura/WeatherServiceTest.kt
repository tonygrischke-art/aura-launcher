package com.aetheria.aura

import com.aetheria.aura.weather.WeatherService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Chat32: the live-fact detection and the code-built reply template are
 * pure, so they are unit-testable. The rule: a reply's numbers come only
 * from fetched JSON — never from the model.
 */
class WeatherServiceTest {

    private val sampleJson = """
        {"current":{"temperature_2m":72.4,"apparent_temperature":70.2,"weather_code":3},
         "daily":{"temperature_2m_max":[78.6],"temperature_2m_min":[60.1],
                  "precipitation_probability_max":[20]}}
    """.trimIndent()

    @Test
    fun `buildReply uses only fetched numbers`() {
        val reply = WeatherService.buildReply(sampleJson, "Denver, US")
        assertEquals(
            "Right now in Denver, US: 72°F, feels like 70°F (partly cloudy). " +
                "Today: high 79°F, low 60°F, 20% chance of rain. (Open-Meteo)",
            reply
        )
    }

    @Test
    fun `buildReply rounds temperatures`() {
        val reply = WeatherService.buildReply(sampleJson, "")
        assertTrue(reply.contains("72°F"))
        assertTrue(reply.contains("high 79°F"))
        assertTrue(reply.contains("low 60°F"))
        assertTrue(reply.startsWith("Right now in your area:"))
    }

    @Test
    fun `weather questions detect across phrasings`() {
        assertTrue(WeatherService.isWeatherQuestion("what's the weather"))
        assertTrue(WeatherService.isWeatherQuestion("is it going to rain today"))
        assertTrue(WeatherService.isWeatherQuestion("what's the temperature"))
        assertTrue(WeatherService.isWeatherQuestion("what's the forecast for tomorrow"))
        assertTrue(WeatherService.isWeatherQuestion("how is it outside"))
    }

    @Test
    fun `weather questions do not over-match chat`() {
        assertFalse(WeatherService.isWeatherQuestion("tell me a joke about rainbows"))
        assertFalse(WeatherService.isWeatherQuestion("my girlfriend is Alisha"))
    }

    @Test
    fun `unsupported live facts get the honest answer path`() {
        assertTrue(WeatherService.isUnsupportedLiveFactQuestion("what's the news"))
        assertTrue(WeatherService.isUnsupportedLiveFactQuestion("what's the stock price of apple"))
        assertTrue(WeatherService.isUnsupportedLiveFactQuestion("did the game score final"))
        assertFalse(WeatherService.isUnsupportedLiveFactQuestion("tell me a joke"))
    }

    @Test
    fun `time date battery questions route to android answers`() {
        assertTrue(WeatherService.isTimeQuestion("what time is it"))
        assertTrue(WeatherService.isDateQuestion("what's the date today"))
        assertTrue(WeatherService.isBatteryQuestion("what's my battery level"))
        assertFalse(WeatherService.isTimeQuestion("what's the weather"))
        assertFalse(WeatherService.isBatteryQuestion("tell me a joke"))
    }

    @Test
    fun `battery question does not match inside longer text`() {
        // A long pasted prompt mentioning battery must not trigger the shortcut.
        val longText = "battery unrestricted settings optimization power saving mode enabled"
        assertFalse(WeatherService.isBatteryQuestion(longText))
        // Short battery queries still match.
        assertTrue(WeatherService.isBatteryQuestion("battery"))
        assertTrue(WeatherService.isBatteryQuestion("charge level"))
    }

    @Test
    fun `weather codes map to words`() {
        assertEquals("clear", WeatherService.describe(0))
        assertEquals("rain", WeatherService.describe(63))
        assertEquals("thunderstorm", WeatherService.describe(95))
    }
}