package com.supernova.brain

import com.supernova.brain.weather.Weather
import com.supernova.brain.weather.WeatherWords
import java.time.LocalDateTime

/**
 * What Nova tells you by herself while you ride, only when it matters right now: rain about to start, or
 * the phone's battery running low. Each is said once, never during a conversation (see the phone side).
 */
object HeadsUp {
    /** Heads-ups wait at least this long before the same kind is said again. */
    const val RAIN_EVERY_MS = 3 * 60 * 60_000L

    /** At or below this, the battery heads-up is said (once until the phone is charged again). */
    const val LOW_BATTERY = 15

    /**
     * "Heads up: rain is likely around 7 PM." when rain is likely within about an hour and it isn't raining
     * yet (then you know already). Null otherwise.
     */
    fun rain(weather: Weather, now: LocalDateTime): String? {
        val soon = weather.rainSoon ?: return null
        if (WeatherWords.raining(weather.code)) return null
        return when ((soon.hour - now.hour + 24) % 24) {
            0 -> "Heads up: rain is likely within the hour."
            1 -> "Heads up: rain is likely around ${TimeWords.clock(soon.hour, 0)}."
            else -> null // later than that: the ride briefing mentions it
        }
    }

    /** "Heads up: your phone battery is at 15 percent." once it's this low and not charging. */
    fun battery(level: Int, charging: Boolean): String? =
        if (!charging && level in 1..LOW_BATTERY) "Heads up: your phone battery is at $level percent." else null
}
