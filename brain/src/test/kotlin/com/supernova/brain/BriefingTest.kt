package com.supernova.brain

import com.supernova.brain.ai.HttpResponse
import com.supernova.brain.ai.HttpTransport
import com.supernova.brain.weather.RainSoon
import com.supernova.brain.weather.Weather
import com.supernova.brain.weather.WeatherClient
import com.supernova.brain.weather.WeatherWords
import kotlinx.coroutines.test.runTest
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The ride briefing when the helmet connects, and the hourly rain it uses. */
class BriefingTest {
    private val evening = LocalDateTime.of(2026, 11, 27, 18, 5)

    @Test
    fun everythingThatMatters() {
        val brief = Briefing.compose(
            BriefingInfo(
                now = evening,
                name = "Talha",
                weather = Weather(28.6, 0, 8.0, rainSoon = RainSoon(19, 70)),
                missedCalls = listOf(MissedCall(Caller("Faisal", "01700000000"), evening.minusMinutes(20))),
                messagesFrom = listOf("Ammu", "Karim", "Ammu"),
                nextReminder = evening.withHour(19).withMinute(30) to "buy fuel",
                battery = 18,
            ),
        )
        assertEquals(
            "Good evening, Talha. It's 29 degrees, clear skies. Rain is likely around 7 PM, so take your raincoat. " +
                "You missed a call from Faisal. You have 3 new messages, from Ammu and Karim. Reminder at 7:30 PM: buy fuel. " +
                "Your phone battery is at 18 percent. Shall I read them?",
            brief.text,
        )
        assertTrue(brief.offersToRead)
    }

    @Test
    fun aQuietMorning() {
        val brief = Briefing.compose(BriefingInfo(now = evening.withHour(8), battery = 90))
        assertEquals("Good morning. SuperNova is ready.", brief.text)
        assertFalse(brief.offersToRead)
    }

    @Test
    fun oneMessageAndManySenders() {
        assertEquals(
            "Hi. You have a new message from Ammu. Shall I read it?",
            Briefing.compose(BriefingInfo(now = evening.withHour(23), messagesFrom = listOf("Ammu"))).text,
        )
        assertTrue(
            "You have 5 new messages, from A, B and 3 others." in
                Briefing.compose(BriefingInfo(now = evening, messagesFrom = listOf("A", "B", "C", "D", "E"))).text,
        )
    }

    @Test
    fun noRainWarningWhenItsAlreadyRaining() {
        val text = Briefing.compose(BriefingInfo(now = evening, weather = Weather(24.0, 63, 35.0, rainSoon = RainSoon(18, 90)))).text
        assertEquals("Good evening. It's 24 degrees, raining. It's windy, 35 kilometres an hour.", text)
    }

    @Test
    fun severalMissedCalls() {
        val calls = listOf(
            MissedCall(Caller(null, "01999124567"), evening, "WhatsApp"),
            MissedCall(Caller("Faisal", "01700000000"), evening.minusHours(1)),
        )
        assertTrue("You missed 2 calls, the last from a number ending in 4 5 6 7." in Briefing.compose(BriefingInfo(evening, missedCalls = calls)).text)
        assertTrue(
            "You missed a WhatsApp call from Karim." in
                Briefing.compose(BriefingInfo(evening, missedCalls = listOf(MissedCall(Caller("Karim", null), evening, "WhatsApp")))).text,
        )
    }

    private class FakeWeb(private val body: String) : HttpTransport {
        override suspend fun postJson(url: String, headers: Map<String, String>, body: String) = error("not used")
        override suspend fun get(url: String) = HttpResponse(200, body)
    }

    @Test
    fun readsTheHourlyRainChance() = runTest {
        val web = FakeWeb(
            """{"current":{"time":"2026-11-27T18:15","temperature_2m":28.6,"weather_code":2,"wind_speed_10m":8.0},""" +
                """"daily":{"time":["2026-11-27","2026-11-28"],"temperature_2m_max":[31.0,30.0],"temperature_2m_min":[21.0,20.0],""" +
                """"precipitation_probability_max":[70,10]},""" +
                """"hourly":{"time":["2026-11-27T17:00","2026-11-27T18:00","2026-11-27T19:00","2026-11-27T20:00","2026-11-27T21:00"],""" +
                """"precipitation_probability":[90,20,40,65,95]}}""",
        )
        // 17:00 is past; of 18, 19 and 20, the first with 50 % or more is 20:00.
        assertEquals(RainSoon(20, 65), WeatherClient(web).forecast(23.8, 90.4)?.rainSoon)
        val dry = FakeWeb(
            """{"current":{"time":"2026-11-27T18:15","temperature_2m":28.6,"weather_code":0,"wind_speed_10m":8.0},""" +
                """"hourly":{"time":["2026-11-27T18:00","2026-11-27T19:00"],"precipitation_probability":[0,10]}}""",
        )
        assertEquals(null, WeatherClient(dry).forecast(23.8, 90.4)?.rainSoon)
    }

    @Test
    fun theWeatherAnswerMentionsRainSoonToo() {
        assertTrue(
            "Rain is likely around 8 PM." in WeatherWords.describe(Weather(28.0, 2, 8.0, rainSoon = RainSoon(20, 65))),
        )
    }
}
