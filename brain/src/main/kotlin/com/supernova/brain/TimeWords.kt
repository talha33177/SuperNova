package com.supernova.brain

import java.time.LocalDateTime

/** Turns times into words Nova can say, and works out what "at 6" means. */
object TimeWords {

    fun clock(hour: Int, minute: Int): String {
        val h = if (hour % 12 == 0) 12 else hour % 12
        val suffix = if (hour < 12) "AM" else "PM"
        return if (minute == 0) "$h $suffix" else "$h:${minute.toString().padStart(2, '0')} $suffix"
    }

    /** "At 6" means the next 6 o'clock: 6 PM if it's afternoon now, or 6 AM tomorrow if it's late evening. */
    fun resolve(time: ReminderTime, now: LocalDateTime): ReminderTime = when (time) {
        is ReminderTime.InMinutes, is ReminderTime.At -> time
        is ReminderTime.AtClock -> {
            val hours = when {
                time.pm == true -> listOf(if (time.hour == 12) 12 else time.hour % 12 + 12)
                time.pm == false -> listOf(if (time.hour == 12) 0 else time.hour % 12)
                time.hour == 0 || time.hour > 12 -> listOf(time.hour)
                else -> listOf(time.hour % 12, time.hour % 12 + 12)
            }
            val nowMinutes = now.hour * 60 + now.minute
            val candidates = hours.map { it * 60 + time.minute }
            val laterToday = candidates.filter { it > nowMinutes }.minOrNull()
            if (laterToday != null) {
                ReminderTime.At(laterToday / 60, laterToday % 60, dayOffset = 0)
            } else {
                val first = candidates.min()
                ReminderTime.At(first / 60, first % 60, dayOffset = 1)
            }
        }
    }

    fun describe(time: ReminderTime): String = when (time) {
        is ReminderTime.InMinutes ->
            if (time.minutes >= 60 && time.minutes % 60 == 0) {
                val hours = time.minutes / 60
                "in $hours hour${if (hours == 1) "" else "s"}"
            } else {
                "in ${time.minutes} minute${if (time.minutes == 1) "" else "s"}"
            }
        is ReminderTime.At -> (if (time.dayOffset == 1) "tomorrow " else "") + "at ${clock(time.hour, time.minute)}"
        is ReminderTime.AtClock -> "at ${clock(time.hour, time.minute)}"
    }
}
