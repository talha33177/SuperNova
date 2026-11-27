package com.supernova.brain

import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One thing on your calendar: Samsung Calendar, Google Calendar or any other calendar on the phone. */
data class CalendarEvent(
    val title: String,
    val start: LocalDateTime,
    /** When it ends; for an all-day event, the start of the day after its last day. */
    val end: LocalDateTime,
    val allDay: Boolean = false,
    val location: String? = null,
)

/**
 * What Nova says about your calendar, short enough to take in on a bike: "what's on today?", "anything
 * tomorrow?", "what's next?", your next event in the ride briefing, and a heads-up just before one while you
 * ride. At most three events are named; the rest are counted.
 */
object Agenda {
    /** How far ahead "what's next?" looks. */
    const val LOOK_AHEAD_DAYS = 7L

    /** The ride briefing mentions your next event when it starts within this many hours. */
    const val BRIEFING_HOURS = 3L

    /** While you ride, Nova gives a heads-up when an event starts within this many minutes. */
    const val HEADS_UP_MINUTES = 15L

    private const val NAMED = 3

    /**
     * The day a request means: "today", "tomorrow", a weekday ("monday": the next one, or today), or a date as
     * YYYY-MM-DD. Null means "what's next": nothing was said, or nothing Nova can read as a day.
     */
    fun dayOf(said: String?, today: LocalDate): LocalDate? {
        val text = said?.trim()?.lowercase()?.removePrefix("on ")?.removePrefix("the ")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        Regex("^(\\d{4}-\\d{2}-\\d{2})").find(text)?.let { return runCatching { LocalDate.parse(it.groupValues[1]) }.getOrNull() }
        when {
            text.startsWith("day after tomorrow") -> return today.plusDays(2)
            text.startsWith("tomorrow") -> return today.plusDays(1)
            text.startsWith("today") || text.startsWith("tonight") || text.startsWith("this morning") ||
                text.startsWith("this afternoon") || text.startsWith("this evening") -> return today
        }
        val next = text.startsWith("next ")
        val name = text.removePrefix("next ").removePrefix("this ").trim()
        val word = name.substringBefore(' ')
        val day = DayOfWeek.entries.firstOrNull { word.length >= 3 && it.name.lowercase().startsWith(word) } ?: return null
        val ahead = (day.value - today.dayOfWeek.value + 7) % 7
        return today.plusDays(if (ahead == 0 && next) 7L else ahead.toLong())
    }

    /**
     * The answer to a calendar request ([said]: a day, "next", or null for "what's on my calendar?"). The phone
     * gives the events between two times ([eventsBetween]); Nova works out which times she needs.
     */
    fun answer(said: String?, now: LocalDateTime, eventsBetween: (from: LocalDateTime, to: LocalDateTime) -> List<CalendarEvent>): String {
        val today = now.toLocalDate()
        val text = said?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        val date = dayOf(text, today)
        return when {
            date != null -> day(eventsBetween(date.atStartOfDay(), date.plusDays(1).atStartOfDay()), date, now)
            text != null && text.startsWith("next") -> next(eventsBetween(today.atStartOfDay(), now.plusDays(LOOK_AHEAD_DAYS)), now)
            else -> overview(eventsBetween(today.atStartOfDay(), now.plusDays(LOOK_AHEAD_DAYS)), now)
        }
    }

    /** "What's on my calendar?": the rest of today, or when nothing's left today, what's next. */
    fun overview(events: List<CalendarEvent>, now: LocalDateTime): String {
        val today = now.toLocalDate()
        val onToday = events.filter { it.overlaps(today) }
        if (onToday.any { it.allDay || it.end > now }) return day(events, today, now)
        val next = next(events, now) // all of today's are over, so this is a later day's
        val clear = next.startsWith("Your calendar is clear")
        return when {
            onToday.isEmpty() -> if (clear) next else "Nothing today. $next"
            clear -> "Nothing else today, and your calendar is clear for the next $LOOK_AHEAD_DAYS days."
            else -> "Nothing else today. $next"
        }
    }

    /** "What's on today / tomorrow / on Monday?": that day's events, or for today the ones not over yet. */
    fun day(events: List<CalendarEvent>, date: LocalDate, now: LocalDateTime): String {
        val today = date == now.toLocalDate()
        val onDay = events.filter { it.overlaps(date) }.sortedWith(order)
        val left = if (today) onDay.filter { it.allDay || it.end > now } else onDay
        val day = dayName(date, now.toLocalDate())
        if (left.isEmpty()) {
            return if (onDay.isNotEmpty()) "Nothing else on your calendar $day." else "Nothing on your calendar $day."
        }
        val more = if (today && left.size < onDay.size) " more" else ""
        val items = left.take(NAMED).map { item(it, date, now) }.toMutableList()
        if (left.size > NAMED) items += "${left.size - NAMED} more"
        val count = if (left.size == 1) "Just one$more thing" else "${countWord(left.size)}$more things"
        return "$count $day: ${list(items)}."
    }

    /** "What's next?": what's on right now, then the next event in the coming week. */
    fun next(events: List<CalendarEvent>, now: LocalDateTime): String {
        val nowOn = events.filter { !it.allDay && it.start <= now && it.end > now }.minByOrNull { it.end }
        val upcoming = events.filter { if (it.allDay) it.start.toLocalDate() > now.toLocalDate() else it.start > now }
            .filter { it.start <= now.plusDays(LOOK_AHEAD_DAYS) }
            .minByOrNull { it.start }
        if (nowOn == null && upcoming == null) return "Your calendar is clear for the next $LOOK_AHEAD_DAYS days."
        val parts = mutableListOf<String>()
        if (nowOn != null) parts += "Right now: ${nowOn.title.spoken()}, until ${clockOn(nowOn.end, now.toLocalDate(), now)}${place(nowOn)}."
        if (upcoming != null) parts += (if (nowOn != null) "Then " else "Next up: ") + whenNext(upcoming, now) + "."
        return parts.joinToString(" ")
    }

    /** Your next timed event, if it starts within [BRIEFING_HOURS]: what the ride briefing mentions. */
    fun nextSoon(events: List<CalendarEvent>, now: LocalDateTime): CalendarEvent? =
        events.filter { !it.allDay && it.start > now && it.start <= now.plusHours(BRIEFING_HOURS) }.minByOrNull { it.start }

    /** For the ride briefing: "Coming up at 4 PM: Dentist, at Square Hospital." */
    fun briefing(event: CalendarEvent, now: LocalDateTime): String {
        val minutes = minutesUntil(event, now)
        val whenIs = if (minutes < 60) "in ${minutesWords(minutes)}" else "at ${TimeWords.clock(event.start.hour, event.start.minute)}"
        return "Coming up $whenIs: ${event.title.spoken()}${place(event)}."
    }

    /** The timed event starting within [HEADS_UP_MINUTES], for the heads-up while you ride. */
    fun dueSoon(events: List<CalendarEvent>, now: LocalDateTime): CalendarEvent? =
        events.filter { !it.allDay && it.start > now && minutesUntil(it, now) <= HEADS_UP_MINUTES }.minByOrNull { it.start }

    /** "Heads up: Dentist starts in 12 minutes, at Square Hospital." */
    fun headsUp(event: CalendarEvent, now: LocalDateTime): String =
        "Heads up: ${event.title.spoken()} starts in ${minutesWords(minutesUntil(event, now))}${place(event)}."

    /** Tells events apart, so each heads-up is said once. */
    fun key(event: CalendarEvent): String = "${event.title}@${event.start}"

    private val order = compareBy<CalendarEvent>({ !it.allDay }, { it.start })

    private fun CalendarEvent.overlaps(date: LocalDate): Boolean {
        val from = date.atStartOfDay()
        val to = date.plusDays(1).atStartOfDay()
        return start < to && (end > from || start >= from)
    }

    /**
     * One event in a day's list: "Dentist at 4 PM", "Ammu's birthday all day", or "Office meeting until 11 AM" for
     * one that's on now (or began on an earlier day). No commas inside, so the list stays easy to follow by ear.
     */
    private fun item(event: CalendarEvent, date: LocalDate, now: LocalDateTime): String = when {
        event.allDay -> "${event.title.spoken()} all day"
        (event.start <= now && event.end > now) || event.start.toLocalDate() < date -> "${event.title.spoken()} until ${clockOn(event.end, date, now)}"
        else -> "${event.title.spoken()} at ${TimeWords.clock(event.start.hour, event.start.minute)}"
    }

    /** "Dentist in 20 minutes", "Dentist at 4 PM, at Square Hospital", "Standup, tomorrow at 10 AM", "Ammu's birthday, on Monday". */
    private fun whenNext(event: CalendarEvent, now: LocalDateTime): String {
        val title = event.title.spoken()
        val date = event.start.toLocalDate()
        if (event.allDay) return "$title, ${dayName(date, now.toLocalDate())}"
        val clock = TimeWords.clock(event.start.hour, event.start.minute)
        val minutes = minutesUntil(event, now)
        return when {
            minutes < 60 -> "$title in ${minutesWords(minutes)}${place(event)}"
            date == now.toLocalDate() -> "$title at $clock${place(event)}"
            else -> "$title, ${dayName(date, now.toLocalDate())} at $clock${place(event)}"
        }
    }

    /** "today", "tomorrow", "on Monday" (this week), or "on Monday 7 December". */
    private fun dayName(date: LocalDate, today: LocalDate): String = when (val ahead = Duration.between(today.atStartOfDay(), date.atStartOfDay()).toDays()) {
        0L -> "today"
        1L -> "tomorrow"
        in 2L..6L -> "on " + date.format(DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH))
        else -> "on " + date.format(DateTimeFormatter.ofPattern(if (ahead in -300L..300L) "EEEE d MMMM" else "EEEE d MMMM yyyy", Locale.ENGLISH))
    }

    /** "11 AM", or "11 AM tomorrow" when that's not on [day] (the day being talked about). */
    private fun clockOn(at: LocalDateTime, day: LocalDate, now: LocalDateTime): String {
        val clock = TimeWords.clock(at.hour, at.minute)
        return if (at.toLocalDate() == day) clock else "$clock ${dayName(at.toLocalDate(), now.toLocalDate())}"
    }

    /** ", at Square Hospital": the first part of the location, unless it's a long address or a meeting link. */
    private fun place(event: CalendarEvent): String {
        val first = event.location?.substringBefore(',')?.substringBefore('\n')?.trim().orEmpty()
        if (first.isEmpty() || first.length > 40 || first.contains("://") || first.startsWith("www.", ignoreCase = true)) return ""
        return ", " + (if (first.startsWith("at ", ignoreCase = true)) first else "at $first")
    }

    private fun minutesUntil(event: CalendarEvent, now: LocalDateTime): Long =
        (Duration.between(now, event.start).seconds + 59) / 60

    private fun minutesWords(minutes: Long): String = if (minutes <= 1) "a minute" else "$minutes minutes"

    private fun countWord(n: Int): String =
        listOf("Zero", "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine", "Ten").getOrNull(n) ?: n.toString()

    private fun list(items: List<String>): String = when (items.size) {
        1 -> items[0]
        2 -> "${items[0]}, and ${items[1]}"
        else -> items.dropLast(1).joinToString(", ") + ", and " + items.last()
    }

    /** Calendar titles are said as written, without a full stop or extra spaces. */
    private fun String.spoken(): String = trim().replace(Regex("\\s+"), " ").trimEnd('.').ifEmpty { "An untitled event" }
}
