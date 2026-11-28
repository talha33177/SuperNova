package com.supernova.brain.weather

import com.supernova.brain.Command
import com.supernova.brain.LocalParser
import com.supernova.brain.LooseParser
import com.supernova.brain.ai.HttpResponse
import com.supernova.brain.ai.HttpTransport
import com.supernova.brain.ai.Tools
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Tomorrow's weather, a weekday's and the week's (asked for on 28 Nov 2026, after Nova said she couldn't). */
class WeatherDaysTest {
    private val today = LocalDate.of(2026, 11, 28) // a Saturday

    private fun day(ahead: Long, code: Int, high: Double, low: Double, rain: Int, wind: Double = 10.0) =
        DayForecast(today.plusDays(ahead), code, high, low, rain, wind)

    private val week = listOf(
        day(0, 0, 28.6, 18.8, 0),
        day(1, 1, 30.4, 19.2, 5), // Sunday
        day(2, 2, 27.0, 18.0, 10), // Monday
        day(3, 61, 25.0, 19.0, 70), // Tuesday
        day(4, 80, 24.4, 18.6, 55), // Wednesday
        day(5, 3, 26.0, 17.0, 20), // Thursday
        day(6, 0, 27.5, 16.6, 0), // Friday
    )
    private val now = Weather(21.2, 0, 8.9, 28.6, 18.8, 0, days = week)

    @Test
    fun answersTheQuestionFromTheRide() {
        // 23:07 on 28 Nov: "Is it going to be warmer tomorrow?" got "I don't have access to tomorrow's forecast".
        assertEquals(Command.Weather(day = "tomorrow"), LocalParser.parse("Is it going to be warmer tomorrow?"))
        assertEquals(
            "Tomorrow: mostly clear, between 19 and 30 degrees. Little chance of rain. A little warmer than today.",
            WeatherWords.forDay(now, "tomorrow", today),
        )
    }

    @Test
    fun aDayThisWeek() {
        assertEquals(
            "On Tuesday: light rain, between 19 and 25 degrees. High chance of rain: 70 percent. Cooler than today.",
            WeatherWords.forDay(now, "tuesday", today),
        )
        assertEquals(
            "On Friday in Sylhet: clear skies, between 17 and 28 degrees. Little chance of rain. About the same temperature as today.",
            WeatherWords.forDay(now, "friday", today, "Sylhet"),
        )
        assertTrue(WeatherWords.forDay(now, "next saturday", today).startsWith("I can only see the next 7 days. The next 7 days:"))
    }

    @Test
    fun theWeek() = assertEquals(
        "The next 7 days: mostly dry, with some clouds, between 17 and 30 degrees. Rain is likely Tuesday and Wednesday.",
        WeatherWords.forDay(now, "week", today),
    )

    @Test
    fun todayIsTheSameAnswerAsBefore() {
        val before = "It's 21 degrees, clear skies. Today between 19 and 29. Little chance of rain."
        assertEquals(before, WeatherWords.forDay(now, null, today))
        assertEquals(before, WeatherWords.forDay(now, "today", today))
        assertEquals(before, WeatherWords.forDay(now.copy(days = emptyList()), "tomorrow", today)) // no daily forecast came
    }

    @Test
    fun understandsDaysAndTheWeek() {
        fun strict(said: String, expected: Command) = assertEquals(expected, LocalParser.parse(said), said)
        strict("what's the weather tomorrow", Command.Weather(day = "tomorrow"))
        strict("weather in Dhaka tomorrow", Command.Weather("Dhaka", "tomorrow"))
        strict("what's the weather like on Friday", Command.Weather(day = "friday"))
        strict("how will the weather be this week", Command.Weather(day = "week"))
        strict("what's the forecast for the week", Command.Weather(day = "week"))
        strict("weather for the next 7 days", Command.Weather(day = "week"))
        strict("tomorrow's weather", Command.Weather(day = "tomorrow"))
        strict("will it rain on Monday", Command.Weather(day = "monday"))
        strict("will it rain today", Command.Weather())
        strict("what's the weather like", Command.Weather())

        fun loose(said: String, expected: Command) = assertEquals(expected, LooseParser.parse(said), said)
        loose("tell me the weather for tomorrow in sylhet", Command.Weather("Sylhet", "tomorrow"))
        loose("any rain expected this week", Command.Weather(day = "week"))
        loose("is it going to be colder on friday", Command.Weather(day = "friday"))
        loose("is it going to rain later", Command.Weather())
    }

    @Test
    fun theAiCanAskForADay() {
        assertEquals(Command.Weather(day = "tomorrow"), Tools.toCommand("get_weather", buildJsonObject { put("day", JsonPrimitive("Tomorrow")) }))
        assertEquals(Command.Weather(), Tools.toCommand("get_weather", buildJsonObject { put("day", JsonPrimitive("today")) }))
        assertEquals(Command.Weather("Dhaka"), Tools.toCommand("get_weather", buildJsonObject { put("place", JsonPrimitive("Dhaka")) }))
    }

    @Test
    fun readsSevenDaysFromOpenMeteo() = runTest {
        val web = object : HttpTransport {
            var lastUrl = ""
            override suspend fun postJson(url: String, headers: Map<String, String>, body: String) = error("not used")
            override suspend fun get(url: String): HttpResponse {
                lastUrl = url
                return HttpResponse(
                    200,
                    """{"current":{"time":"2026-11-28T23:00","temperature_2m":21.2,"weather_code":0,"wind_speed_10m":8.9},""" +
                        """"daily":{"time":["2026-11-28","2026-11-29"],"weather_code":[0,61],"temperature_2m_max":[28.6,25.0],""" +
                        """"temperature_2m_min":[18.8,19.0],"precipitation_probability_max":[0,70],"wind_speed_10m_max":[12.0,31.0]}}""",
                )
            }
        }
        val weather = WeatherClient(web).forecast(23.81, 90.41)!!
        assertEquals(
            listOf(DayForecast(today, 0, 28.6, 18.8, 0, 12.0), DayForecast(today.plusDays(1), 61, 25.0, 19.0, 70, 31.0)),
            weather.days,
        )
        assertTrue("forecast_days=7" in web.lastUrl && "weather_code,temperature_2m_max" in web.lastUrl, web.lastUrl)
        assertEquals(
            "Tomorrow: light rain, between 19 and 25 degrees. High chance of rain: 70 percent. Windy, up to 31 kilometres an hour. Cooler than today.",
            WeatherWords.forDay(weather, "tomorrow", today),
        )
    }
}
