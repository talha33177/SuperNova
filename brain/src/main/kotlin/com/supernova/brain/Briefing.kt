package com.supernova.brain

import com.supernova.brain.weather.Weather
import com.supernova.brain.weather.WeatherWords
import java.time.LocalDateTime
import kotlin.math.roundToInt

/** What Nova knows when your helmet or earbuds connect, for the ride briefing. */
data class BriefingInfo(
    val now: LocalDateTime,
    val name: String? = null,
    val weather: Weather? = null,
    /** Calls you didn't take since the last briefing, newest first. */
    val missedCalls: List<MissedCall> = emptyList(),
    /** Who your unread personal messages are from, oldest first: a name once per message. */
    val messagesFrom: List<String> = emptyList(),
    /** Your next calendar event, when it starts within three hours (see Agenda.nextSoon). */
    val nextEvent: CalendarEvent? = null,
    /** Your next reminder in the coming two hours: when, and what. */
    val nextReminder: Pair<LocalDateTime, String>? = null,
    /** The phone's battery, in percent. */
    val battery: Int? = null,
)

/** The spoken briefing, and whether it ends by offering to read your messages ("Shall I read them?"). */
data class BriefingText(val text: String, val offersToRead: Boolean)

/**
 * The ride briefing: when your helmet connects, Nova tells you in a few short sentences only what
 * matters right now, the way JARVIS would: "Good evening, Talha. It's 29 degrees, clear skies. Rain is
 * likely around 7 PM, so take your raincoat. You missed a call from Faisal. You have 3 new messages,
 * from Ammu and Karim. Shall I read them?" Anything that's empty is left out.
 */
object Briefing {
    fun compose(info: BriefingInfo): BriefingText {
        val parts = mutableListOf(greeting(info.now.hour, info.name))
        info.weather?.let { parts += weather(it) }
        calls(info.missedCalls)?.let { parts += it }
        val messages = messages(info.messagesFrom)
        messages?.let { parts += it }
        info.nextEvent?.let { parts += Agenda.briefing(it, info.now) }
        info.nextReminder?.let { (at, text) -> parts += "Reminder at ${TimeWords.clock(at.hour, at.minute)}: ${text.trim().trimEnd('.')}." }
        info.battery?.takeIf { it < LOW_BATTERY }?.let { parts += "Your phone battery is at $it percent." }
        if (parts.size == 1) parts += "SuperNova is ready."
        if (messages != null) parts += if (info.messagesFrom.size == 1) "Shall I read it?" else "Shall I read them?"
        return BriefingText(parts.joinToString(" "), offersToRead = messages != null)
    }

    private const val LOW_BATTERY = 25

    private fun greeting(hour: Int, name: String?): String {
        val hello = when (hour) {
            in 5..11 -> "Good morning"
            in 12..16 -> "Good afternoon"
            in 17..21 -> "Good evening"
            else -> "Hi"
        }
        return if (name != null) "$hello, $name." else "$hello."
    }

    /** "It's 29 degrees, clear skies." plus what matters on a bike: rain coming, and wind. */
    private fun weather(w: Weather): String {
        val parts = mutableListOf("It's ${w.temperature.roundToInt()} degrees, ${WeatherWords.condition(w.code)}.")
        w.rainSoon?.takeIf { !WeatherWords.raining(w.code) }?.let {
            parts += "Rain is likely around ${TimeWords.clock(it.hour, 0)}, so take your raincoat."
        }
        if (w.windKmh >= 30) parts += "It's windy, ${w.windKmh.roundToInt()} kilometres an hour."
        return parts.joinToString(" ")
    }

    private fun calls(calls: List<MissedCall>): String? = when (calls.size) {
        0 -> null
        1 -> "You missed ${calls[0].app?.let { "a $it call" } ?: "a call"} from ${calls[0].caller.spoken}."
        else -> "You missed ${calls.size} calls, the last from ${calls[0].caller.spoken}."
    }

    private fun messages(from: List<String>): String? {
        if (from.isEmpty()) return null
        val names = from.distinct()
        val who = when {
            names.size == 1 -> names[0]
            names.size <= 3 -> names.dropLast(1).joinToString(", ") + " and " + names.last()
            else -> names.take(2).joinToString(", ") + " and ${names.size - 2} others"
        }
        return if (from.size == 1) "You have a new message from $who." else "You have ${from.size} new messages, from $who."
    }
}
