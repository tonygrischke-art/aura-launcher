package com.aetheria.aura.weather

import android.content.Context
import android.location.LocationManager
import android.net.Uri
import android.util.Log
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Live data from code, never from the model (Chat32).
 *
 * Aura must never invent live data. Weather is the one live fact with a
 * real tool here: Open-Meteo (no API key). Everything else live — news,
 * prices, scores — gets the honest "I can't check that yet." Time, date
 * and battery come from Android APIs.
 *
 * Every network step is logged with the URL and the raw JSON so the
 * answer can be audited from logcat (tag AURA_WEATHER).
 */
object WeatherService {

    const val TAG = "AURA_WEATHER"

    private const val BASE = "https://api.open-meteo.com/v1/forecast"

    // ------------------------------------------------------------ detection

    /**
     * True when the text asks about the weather — temperature, forecast,
     * rain, "outside". Kept deliberately broad: a wrong "true" costs one
     * honest API answer; a false negative lets the model invent a number.
     */
    fun isWeatherQuestion(text: String): Boolean {
        val t = text.lowercase(Locale.US)
        // Word boundaries only: a substring "rain" would fire on "rainbow"
        // and "snow" on "snowman" (caught by the unit test).
        if (Regex(
                "\\b(rain|rainy|raining|snow|snowing|sunny|cloudy|" +
                    "windy|weather|temperature|forecast)\\b",
                RegexOption.IGNORE_CASE
            ).containsMatchIn(t)
        ) {
            return true
        }
        return t.contains("hot outside") || t.contains("cold outside") ||
            t.contains("outside feel") || t.contains("how is it outside") ||
            t.contains("how's it outside") || t.contains("hows it outside") ||
            t.contains("what's it like out") || t.contains("whats it like out")
    }

    /**
     * Live facts this build has NO tool for. The model must never answer
     * these — the code answers "I can't check that yet." instead.
     */
    fun isUnsupportedLiveFactQuestion(text: String): Boolean {
        val t = text.lowercase(Locale.US)
        return t.contains("news") || t.contains("headline") ||
            t.contains("stock") || t.contains("bitcoin") || t.contains("crypto") ||
            t.contains("price of") || t.contains("share price") ||
            t.contains("election") || t.contains("score") ||
            t.contains("traffic") || t.contains("exchange rate")
    }

    /** "what time is it" / "current time" — answered from the Android clock. */
    fun isTimeQuestion(text: String): Boolean =
        Regex("\\b(what.*time|time is it|current time)\\b", RegexOption.IGNORE_CASE)
            .containsMatchIn(text)

    /** "what's the date" / "what day is it" — answered from the Android clock. */
    fun isDateQuestion(text: String): Boolean =
        Regex("\\b(what.*date|what day is it|todays date|today's date)\\b", RegexOption.IGNORE_CASE)
            .containsMatchIn(text)

    /** "battery" / "charge level" — answered from the Android battery API. */
    fun isBatteryQuestion(text: String): Boolean {
        val t = text.trim()
        // Keyword shortcuts only fire on short messages; never match a keyword
        // found inside a longer pasted text.
        if (t.length > 60) return false
        return Regex("\\b(battery|charge level|power level)\\b", RegexOption.IGNORE_CASE)
            .containsMatchIn(t)
    }

    // ------------------------------------------------------------- answers

    fun timeAnswer(): String =
        "It's " + SimpleDateFormat("h:mm a", Locale.US).format(Date()) + "."

    fun dateAnswer(): String =
        "Today is " + SimpleDateFormat("EEEE, MMMM d, yyyy", Locale.US).format(Date()) + "."

    fun batteryAnswer(context: Context): String {
        val bm = context.getSystemService(Context.BATTERY_SERVICE)
            as? android.os.BatteryManager ?: return "I can't read the battery right now."
        val level = bm.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)
        return if (level in 0..100) "Battery is at $level%." else "I can't read the battery right now."
    }

    /**
     * Full weather turn: location -> Open-Meteo -> a code-built reply.
     * Every failure is honest and specific; there is no model fallback.
     */
    fun weatherReply(context: Context): String {
        val loc = lastKnownLocation(context)
            ?: return "I can't get your location right now. Turn on location in " +
                "Settings and ask again."
        Log.i(TAG, "location lat=${loc.first} lon=${loc.second}")
        val json = try {
            fetch(loc.first, loc.second)
        } catch (e: Exception) {
            Log.w(TAG, "fetch failed: ${e.javaClass.simpleName}: ${e.message}")
            return "I can't reach the weather service right now (${e.javaClass.simpleName}). " +
                "Ask again when you're online."
        }
        Log.i(TAG, "response $json")
        return try {
            val place = placeName(context, loc.first, loc.second)
            val reply = buildReply(json, place)
            Log.i(TAG, "reply $reply")
            reply
        } catch (e: Exception) {
            Log.w(TAG, "parse failed: ${e.javaClass.simpleName}: ${e.message}")
            "The weather service sent something I couldn't read. Ask again in a minute."
        }
    }

    /** Build the reply from the Open-Meteo JSON. Pure: no Android, no network. */
    fun buildReply(json: String, place: String): String {
        val root = JSONObject(json)
        val cur = root.getJSONObject("current")
        val now = Math.round(cur.getDouble("temperature_2m")).toInt()
        val feels = Math.round(cur.getDouble("apparent_temperature")).toInt()
        val code = cur.optInt("weather_code", -1)
        val daily = root.getJSONObject("daily")
        val hi = Math.round(daily.getJSONArray("temperature_2m_max").getDouble(0)).toInt()
        val lo = Math.round(daily.getJSONArray("temperature_2m_min").getDouble(0)).toInt()
        val rain = Math.round(
            daily.getJSONArray("precipitation_probability_max").getDouble(0)
        ).toInt()
        val where = if (place.isBlank()) "your area" else place
        return "Right now in $where: $now°F, feels like $feels°F (${describe(code)}). " +
            "Today: high $hi°F, low $lo°F, $rain% chance of rain. (Open-Meteo)"
    }

    /** WMO weather codes -> words. Pure. */
    fun describe(code: Int): String = when (code) {
        0 -> "clear"
        1, 2, 3 -> "partly cloudy"
        45, 48 -> "fog"
        51, 53, 55, 56, 57 -> "drizzle"
        61, 63, 65, 66, 67 -> "rain"
        71, 73, 75, 77 -> "snow"
        80, 81, 82 -> "rain showers"
        85, 86 -> "snow showers"
        95 -> "thunderstorm"
        96, 99 -> "thunderstorm with hail"
        else -> "current conditions"
    }

    // -------------------------------------------------------------- internals

    private fun fetch(lat: Double, lon: Double): String {
        val url = Uri.parse(BASE).buildUpon()
            .appendQueryParameter("latitude", lat.toString())
            .appendQueryParameter("longitude", lon.toString())
            .appendQueryParameter(
                "current", "temperature_2m,apparent_temperature,weather_code"
            )
            .appendQueryParameter(
                "daily", "temperature_2m_max,temperature_2m_min,precipitation_probability_max"
            )
            .appendQueryParameter("temperature_unit", "fahrenheit")
            .appendQueryParameter("timezone", "auto")
            .appendQueryParameter("forecast_days", "1")
            .build()
            .toString()
        Log.i(TAG, "request $url")
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 8000
            conn.readTimeout = 10000
            conn.requestMethod = "GET"
            val status = conn.responseCode
            if (status !in 200..299) throw java.io.IOException("HTTP $status")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun lastKnownLocation(context: Context): Pair<Double, Double>? {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return null
        val providers = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        )
        for (p in providers) {
            val loc = try {
                if (!lm.isProviderEnabled(p)) null else lm.getLastKnownLocation(p)
            } catch (_: SecurityException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
            if (loc != null) return loc.latitude to loc.longitude
        }
        return null
    }

    private fun placeName(context: Context, lat: Double, lon: Double): String {
        return try {
            @Suppress("DEPRECATION")
            val list = android.location.Geocoder(context, Locale.US)
                .getFromLocation(lat, lon, 1)
            list?.firstOrNull()?.let { a ->
                val city = a.locality ?: a.subAdminArea ?: a.adminArea
                if (a.countryCode != null) "$city, ${a.countryCode}" else city
            } ?: "$lat, $lon"
        } catch (_: Exception) {
            "$lat, $lon"
        }
    }
}