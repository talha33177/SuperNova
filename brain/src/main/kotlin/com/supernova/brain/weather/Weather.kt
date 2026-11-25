package com.supernova.brain.weather

import com.supernova.brain.ai.HttpTransport
import com.supernova.brain.ai.OkHttpTransport
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import java.net.URLEncoder
import kotlin.math.roundToInt

data class Place(val name: String, val latitude: Double, val longitude: Double)

/** Today's weather: now (temperature in °C, WMO weather code, wind in km/h) plus today's range and rain chance. */
data class Weather(
    val temperature: Double,
    val code: Int,
    val windKmh: Double,
    val high: Double? = null,
    val low: Double? = null,
    val rainChance: Int? = null,
)

/** Free weather from Open-Meteo (open-meteo.com): no key and no account needed. */
class WeatherClient(private val http: HttpTransport = OkHttpTransport()) {

    /** Finds a place by name ("Dhaka", "Cox's Bazar"), or null if Open-Meteo doesn't know it. */
    suspend fun findPlace(name: String): Place? {
        val url = "https://geocoding-api.open-meteo.com/v1/search?count=1&language=en&format=json&name=" +
            URLEncoder.encode(name, "UTF-8")
        val first = (getJson(url)?.get("results") as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        val latitude = first.number("latitude") ?: return null
        val longitude = first.number("longitude") ?: return null
        return Place(first.text("name") ?: name, latitude, longitude)
    }

    suspend fun forecast(latitude: Double, longitude: Double): Weather? {
        val url = "https://api.open-meteo.com/v1/forecast?latitude=$latitude&longitude=$longitude" +
            "&current=temperature_2m,weather_code,wind_speed_10m" +
            "&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max" +
            "&forecast_days=1&timezone=auto"
        val json = getJson(url) ?: return null
        val current = json["current"] as? JsonObject ?: return null
        val daily = json["daily"] as? JsonObject
        return Weather(
            temperature = current.number("temperature_2m") ?: return null,
            code = current.number("weather_code")?.toInt() ?: return null,
            windKmh = current.number("wind_speed_10m") ?: 0.0,
            high = daily.firstNumber("temperature_2m_max"),
            low = daily.firstNumber("temperature_2m_min"),
            rainChance = daily.firstNumber("precipitation_probability_max")?.roundToInt(),
        )
    }

    private suspend fun getJson(url: String): JsonObject? {
        val response = http.get(url)
        if (response.code !in 200..299) return null
        return runCatching { Json.parseToJsonElement(response.body) as? JsonObject }.getOrNull()
    }

    private fun JsonObject.number(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull
    private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject?.firstNumber(key: String): Double? =
        ((this?.get(key) as? JsonArray)?.firstOrNull() as? JsonPrimitive)?.doubleOrNull
}

/** Turns the weather into a short spoken report, with what matters on a bike: rain and wind. */
object WeatherWords {
    fun describe(weather: Weather, place: String? = null): String {
        val start = if (place != null) "In $place it's" else "It's"
        val parts = mutableListOf("$start ${weather.temperature.roundToInt()} degrees, ${condition(weather.code)}.")
        val high = weather.high?.roundToInt()
        val low = weather.low?.roundToInt()
        if (high != null && low != null) parts += "Today between $low and $high."
        weather.rainChance?.let { chance ->
            parts += when {
                chance >= 60 -> "High chance of rain: $chance percent."
                chance >= 30 -> "$chance percent chance of rain."
                else -> "Little chance of rain."
            }
        }
        if (weather.windKmh >= 30) parts += "It's windy: ${weather.windKmh.roundToInt()} kilometres an hour."
        return parts.joinToString(" ")
    }

    /** WMO weather codes, as used by Open-Meteo. */
    fun condition(code: Int): String = when (code) {
        0 -> "clear skies"
        1 -> "mostly clear"
        2 -> "partly cloudy"
        3 -> "cloudy"
        45, 48 -> "foggy"
        51, 53, 55, 56, 57 -> "drizzling"
        61 -> "light rain"
        63, 66 -> "raining"
        65, 67 -> "heavy rain"
        71, 73, 75, 77, 85, 86 -> "snowing"
        80 -> "light showers"
        81 -> "showers"
        82 -> "heavy showers"
        95 -> "thunderstorms"
        96, 99 -> "thunderstorms with hail"
        else -> "changeable"
    }
}
