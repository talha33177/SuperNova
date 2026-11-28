package com.supernova.brain.weather

import com.supernova.brain.Agenda
import com.supernova.brain.TimeWords
import com.supernova.brain.ai.HttpTransport
import com.supernova.brain.ai.OkHttpTransport
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import java.net.URLEncoder
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

data class Place(val name: String, val latitude: Double, val longitude: Double)

/**
 * Today's weather: now (temperature in °C, WMO weather code, wind in km/h) plus today's range and rain
 * chance, and [rainSoon]: rain likely within the next three hours. [days] is the forecast for today and
 * the next 6 days, today first.
 */
data class Weather(
    val temperature: Double,
    val code: Int,
    val windKmh: Double,
    val high: Double? = null,
    val low: Double? = null,
    val rainChance: Int? = null,
    val rainSoon: RainSoon? = null,
    val days: List<DayForecast> = emptyList(),
)

/** One day of the forecast: its weather code, range in °C, rain chance in % and strongest wind in km/h. */
data class DayForecast(
    val date: LocalDate,
    val code: Int,
    val high: Double,
    val low: Double,
    val rainChance: Int? = null,
    val windKmh: Double? = null,
)

/** The first hour (0–23, local time) in the next three with a [chance] of rain of 50 % or more. */
data class RainSoon(val hour: Int, val chance: Int)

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
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,wind_speed_10m_max" +
            "&hourly=precipitation_probability&forecast_days=7&timezone=auto"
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
            rainSoon = rainSoon(json["hourly"] as? JsonObject, current.text("time")),
            days = days(daily),
        )
    }

    /** The daily forecast, in the place's own time zone; a day missing its code or range is left out. */
    private fun days(daily: JsonObject?): List<DayForecast> {
        val dates = (daily?.get("time") as? JsonArray)?.map { (it as? JsonPrimitive)?.contentOrNull } ?: return emptyList()
        fun numbers(key: String) = (daily[key] as? JsonArray)?.map { (it as? JsonPrimitive)?.doubleOrNull }.orEmpty()
        val codes = numbers("weather_code")
        val highs = numbers("temperature_2m_max")
        val lows = numbers("temperature_2m_min")
        val rain = numbers("precipitation_probability_max")
        val wind = numbers("wind_speed_10m_max")
        return dates.indices.mapNotNull { i ->
            DayForecast(
                date = dates[i]?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return@mapNotNull null,
                code = codes.getOrNull(i)?.toInt() ?: return@mapNotNull null,
                high = highs.getOrNull(i) ?: return@mapNotNull null,
                low = lows.getOrNull(i) ?: return@mapNotNull null,
                rainChance = rain.getOrNull(i)?.roundToInt(),
                windKmh = wind.getOrNull(i),
            )
        }
    }

    /** From the hourly forecast: the first of the next three hours (this one included) with a 50 % or higher rain chance. */
    private fun rainSoon(hourly: JsonObject?, now: String?): RainSoon? {
        val times = (hourly?.get("time") as? JsonArray)?.map { (it as? JsonPrimitive)?.contentOrNull } ?: return null
        val chances = (hourly["precipitation_probability"] as? JsonArray)?.map { (it as? JsonPrimitive)?.doubleOrNull } ?: return null
        val thisHour = now?.take(13) ?: return null // "2026-11-27T18"
        val from = times.indexOfFirst { it != null && it.take(13) >= thisHour }
        if (from < 0) return null
        for (i in from until minOf(from + 3, times.size)) {
            val chance = chances.getOrNull(i)?.roundToInt() ?: continue
            val hour = times[i]?.substring(11, 13)?.toIntOrNull() ?: continue
            if (chance >= 50) return RainSoon(hour, chance)
        }
        return null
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
        weather.rainSoon?.takeIf { !raining(weather.code) }?.let { parts += "Rain is likely around ${TimeWords.clock(it.hour, 0)}." }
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

    /**
     * The weather for the day you asked about: [day] null or "today" for now and today, "tomorrow", a weekday,
     * YYYY-MM-DD, or anything with "week" or "days" in it for the next 7 days. [today] is the phone's date.
     */
    fun forDay(weather: Weather, day: String?, today: LocalDate, place: String? = null): String {
        val said = day?.trim()?.lowercase()?.takeIf { it.isNotEmpty() && it != "now" && it != "today" } ?: return describe(weather, place)
        if (weather.days.isEmpty()) return describe(weather, place)
        if (Regex("\\b(?:week|weekend|days)\\b").containsMatchIn(said)) return describeWeek(weather.days, place)
        val date = Agenda.dayOf(said, today) ?: return describeWeek(weather.days, place)
        val index = weather.days.indexOfFirst { it.date == date }
        return when {
            date == today || index == 0 -> describe(weather, place)
            index > 0 -> describeDay(weather.days, index, place)
            else -> "I can only see the next ${weather.days.size} days. " + describeWeek(weather.days, place)
        }
    }

    /** "Tomorrow: clear skies, between 18 and 29 degrees. Little chance of rain. A little warmer than today." */
    fun describeDay(days: List<DayForecast>, index: Int, place: String? = null): String {
        val day = days[index]
        val label = if (index == 1) "Tomorrow" else "On ${weekday(day.date)}"
        val where = place?.let { " in $it" } ?: ""
        val parts = mutableListOf("$label$where: ${dayCondition(day.code)}, between ${day.low.roundToInt()} and ${day.high.roundToInt()} degrees.")
        rain(day.rainChance)?.let { parts += it }
        day.windKmh?.takeIf { it >= 30 }?.let { parts += "Windy, up to ${it.roundToInt()} kilometres an hour." }
        if (index > 0) parts += compared(day.high - days[0].high)
        return parts.joinToString(" ")
    }

    /** "The next 7 days: mostly clear, between 17 and 30 degrees. Rain is likely Thursday and Friday." */
    fun describeWeek(days: List<DayForecast>, place: String? = null): String {
        val where = place?.let { " in $it" } ?: ""
        val low = days.minOf { it.low }.roundToInt()
        val high = days.maxOf { it.high }.roundToInt()
        val parts = mutableListOf("The next ${days.size} days$where: ${weekCondition(days)}, between $low and $high degrees.")
        val wet = days.withIndex().filter { (it.value.rainChance ?: 0) >= 50 }.map { dayWord(it.value.date, it.index) }
        parts += when {
            wet.isEmpty() -> "No rain expected."
            wet.size >= 5 -> "Rain is likely most days."
            else -> "Rain is likely ${joined(wet)}."
        }
        val hottest = days.withIndex().maxBy { it.value.high }
        if (hottest.value.high >= 33) parts += "Hottest ${dayWord(hottest.value.date, hottest.index)}: ${hottest.value.high.roundToInt()} degrees."
        return parts.joinToString(" ")
    }

    private fun rain(chance: Int?): String? = chance?.let {
        when {
            it >= 60 -> "High chance of rain: $it percent."
            it >= 30 -> "$it percent chance of rain."
            else -> "Little chance of rain."
        }
    }

    /** Another day's high against today's: a degree or so either way is "about the same". */
    private fun compared(diff: Double): String = when {
        diff >= 3 -> "Warmer than today."
        diff >= 1.5 -> "A little warmer than today."
        diff <= -3 -> "Cooler than today."
        diff <= -1.5 -> "A little cooler than today."
        else -> "About the same temperature as today."
    }

    private fun weekCondition(days: List<DayForecast>): String = when {
        days.count { it.code <= 1 } * 2 >= days.size -> "mostly clear"
        days.count { it.code <= 3 } * 2 >= days.size -> "mostly dry, with some clouds"
        days.count { raining(it.code) } * 2 >= days.size -> "rainy"
        else -> "changeable"
    }

    private fun dayWord(date: LocalDate, index: Int) = when (index) {
        0 -> "today"
        1 -> "tomorrow"
        else -> weekday(date)
    }

    private fun weekday(date: LocalDate) = date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)

    private fun joined(items: List<String>) = if (items.size == 1) items.single() else items.dropLast(1).joinToString(", ") + " and " + items.last()

    /** A day's weather as a thing, not "it's raining" ("Tomorrow: light rain"). */
    fun dayCondition(code: Int): String = when (code) {
        0 -> "clear skies"
        1 -> "mostly clear"
        2 -> "partly cloudy"
        3 -> "cloudy"
        45, 48 -> "fog"
        51, 53, 55, 56, 57 -> "drizzle"
        61 -> "light rain"
        63, 66 -> "rain"
        65, 67 -> "heavy rain"
        71, 73, 75, 77, 85, 86 -> "snow"
        80 -> "light showers"
        81 -> "showers"
        82 -> "heavy showers"
        95 -> "thunderstorms"
        96, 99 -> "thunderstorms with hail"
        else -> "changeable weather"
    }

    /** True when the weather code means it's raining (drizzle, rain, showers or thunderstorms) right now. */
    fun raining(code: Int): Boolean = code in 51..67 || code in 80..82 || code in 95..99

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
