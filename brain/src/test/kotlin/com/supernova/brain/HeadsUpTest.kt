package com.supernova.brain

import com.supernova.brain.weather.RainSoon
import com.supernova.brain.weather.Weather
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HeadsUpTest {
    private val sixPm = LocalDateTime.of(2026, 11, 28, 18, 20)

    @Test
    fun rainAboutToStart() {
        assertEquals("Heads up: rain is likely around 7 PM.", HeadsUp.rain(Weather(27.0, 2, 8.0, rainSoon = RainSoon(19, 70)), sixPm))
        assertEquals("Heads up: rain is likely within the hour.", HeadsUp.rain(Weather(27.0, 3, 8.0, rainSoon = RainSoon(18, 80)), sixPm))
    }

    @Test
    fun quietWhenItsLaterAlreadyRainingOrDry() {
        assertNull(HeadsUp.rain(Weather(27.0, 2, 8.0, rainSoon = RainSoon(20, 70)), sixPm)) // two hours away
        assertNull(HeadsUp.rain(Weather(24.0, 63, 8.0, rainSoon = RainSoon(18, 90)), sixPm)) // you know already
        assertNull(HeadsUp.rain(Weather(27.0, 0, 8.0), sixPm))
        // Around midnight the next hour is 0.
        assertEquals(
            "Heads up: rain is likely around 12 AM.",
            HeadsUp.rain(Weather(25.0, 2, 8.0, rainSoon = RainSoon(0, 60)), sixPm.withHour(23)),
        )
    }

    @Test
    fun lowBattery() {
        assertEquals("Heads up: your phone battery is at 15 percent.", HeadsUp.battery(15, charging = false))
        assertNull(HeadsUp.battery(15, charging = true))
        assertNull(HeadsUp.battery(40, charging = false))
        assertNull(HeadsUp.battery(0, charging = false)) // 0 means unknown
    }
}
