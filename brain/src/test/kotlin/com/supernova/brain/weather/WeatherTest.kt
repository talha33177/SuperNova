package com.supernova.brain.weather

import com.supernova.brain.ai.HttpResponse
import com.supernova.brain.ai.HttpTransport
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WeatherTest {
    /** Answers every GET with [body] and remembers the URL. */
    private class FakeWeb(private val body: String, private val code: Int = 200) : HttpTransport {
        var lastUrl = ""
        override suspend fun postJson(url: String, headers: Map<String, String>, body: String) = error("not used")
        override suspend fun get(url: String): HttpResponse {
            lastUrl = url
            return HttpResponse(code, body)
        }
    }

    @Test
    fun describesAQuietDay() = assertEquals(
        "It's 24 degrees, partly cloudy. Today between 19 and 28. Little chance of rain.",
        WeatherWords.describe(Weather(temperature = 23.6, code = 2, windKmh = 10.0, high = 27.8, low = 18.9, rainChance = 10)),
    )

    @Test
    fun warnsAboutRainAndWind() {
        val text = WeatherWords.describe(Weather(20.0, 63, 35.0, 22.0, 18.0, 80), "Chittagong")
        assertTrue(text.startsWith("In Chittagong it's 20 degrees, raining."), text)
        assertTrue("High chance of rain: 80 percent." in text, text)
        assertTrue("windy" in text, text)
    }

    @Test
    fun readsOpenMeteosForecast() = runTest {
        val web = FakeWeb(
            """{"current":{"time":"2026-11-24T23:30","temperature_2m":21.3,"weather_code":2,"wind_speed_10m":5.4},""" +
                """"daily":{"time":["2026-11-24"],"temperature_2m_max":[27.1],"temperature_2m_min":[18.9],"precipitation_probability_max":[5]}}""",
        )
        assertEquals(Weather(21.3, 2, 5.4, 27.1, 18.9, 5), WeatherClient(web).forecast(23.81, 90.41))
        assertTrue("latitude=23.81&longitude=90.41" in web.lastUrl, web.lastUrl)
    }

    @Test
    fun findsAPlaceByName() = runTest {
        val web = FakeWeb("""{"results":[{"name":"Dhaka","latitude":23.7104,"longitude":90.40744,"country":"Bangladesh"}]}""")
        assertEquals(Place("Dhaka", 23.7104, 90.40744), WeatherClient(web).findPlace("dhaka"))
    }

    @Test
    fun unknownPlaceGivesNull() = runTest {
        assertNull(WeatherClient(FakeWeb("""{"generationtime_ms":0.5}""")).findPlace("Nowhereville"))
    }

    @Test
    fun serviceErrorGivesNull() = runTest {
        assertNull(WeatherClient(FakeWeb("oops", code = 500)).forecast(1.0, 2.0))
    }
}
