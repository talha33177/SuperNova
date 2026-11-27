package com.supernova.brain

import com.supernova.brain.ai.Tools
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AgendaTest {
    // Saturday 28 November 2026, 2 PM.
    private val today = LocalDate.of(2026, 11, 28)
    private val twoPm = today.atTime(14, 0)

    private fun at(day: LocalDate, hour: Int, minute: Int = 0) = day.atTime(hour, minute)
    private fun event(title: String, start: LocalDateTime, minutes: Long = 60, location: String? = null) =
        CalendarEvent(title, start, start.plusMinutes(minutes), location = location)
    private fun allDay(title: String, day: LocalDate) = CalendarEvent(title, day.atStartOfDay(), day.plusDays(1).atStartOfDay(), allDay = true)

    private val standup = event("Standup", at(today, 10), 30)
    private val lunch = event("Lunch with Faisal", at(today, 13, 30))
    private val dentist = event("Dentist", at(today, 16), 30, location = "Square Hospital, Panthapath, Dhaka")
    private val gym = event("Gym", at(today, 18))
    private val birthday = allDay("Ammu's birthday", today)
    private val saturday = listOf(standup, lunch, dentist, gym, birthday)

    @Test
    fun whatsOnTodayNamesWhatsLeft() {
        assertEquals(
            "Four more things today: Ammu's birthday all day, Lunch with Faisal until 2:30 PM, Dentist at 4 PM, and 1 more.",
            Agenda.day(saturday, today, twoPm),
        )
        assertEquals("Just one more thing today: Gym at 6 PM.", Agenda.day(listOf(standup, gym), today, twoPm))
        assertEquals("Nothing else on your calendar today.", Agenda.day(listOf(standup), today, twoPm))
        assertEquals("Nothing on your calendar today.", Agenda.day(emptyList(), today, twoPm))
    }

    @Test
    fun otherDays() {
        val tomorrow = today.plusDays(1)
        assertEquals("Just one thing tomorrow: Standup at 10 AM.", Agenda.day(listOf(event("Standup", at(tomorrow, 10))), tomorrow, twoPm))
        assertEquals("Nothing on your calendar tomorrow.", Agenda.day(emptyList(), tomorrow, twoPm))
        val monday = today.plusDays(2)
        assertEquals(
            "Two things on Monday: Office at 9:30 AM, and Dinner at Karim's at 8 PM.",
            Agenda.day(listOf(event("Dinner at Karim's", at(monday, 20)), event("Office", at(monday, 9, 30))), monday, twoPm),
        )
        // Something from Sunday evening to Monday ends on Monday.
        val trip = CalendarEvent("Trip to Sylhet", at(tomorrow, 18), at(monday, 20))
        assertEquals("Just one thing on Monday: Trip to Sylhet until 8 PM.", Agenda.day(listOf(trip), monday, twoPm))
        assertEquals("Nothing on your calendar on Saturday 12 December.", Agenda.day(emptyList(), today.plusDays(14), twoPm))
    }

    @Test
    fun whatsNext() {
        assertEquals(
            "Right now: Lunch with Faisal, until 2:30 PM. Then Dentist at 4 PM, at Square Hospital.",
            Agenda.next(saturday, twoPm),
        )
        assertEquals("Next up: Dentist in 15 minutes, at Square Hospital.", Agenda.next(saturday, at(today, 15, 45)))
        val tomorrow = today.plusDays(1)
        assertEquals("Next up: Standup, tomorrow at 10 AM.", Agenda.next(listOf(event("Standup", at(tomorrow, 10))), at(today, 21)))
        assertEquals("Next up: Victory Day, on Wednesday.", Agenda.next(listOf(allDay("Victory Day", today.plusDays(4))), at(today, 21)))
        assertEquals("Your calendar is clear for the next 7 days.", Agenda.next(listOf(standup), at(today, 21)))
    }

    @Test
    fun overviewFallsBackToWhatsNext() {
        val tomorrow = today.plusDays(1)
        val standupTomorrow = event("Standup", at(tomorrow, 10))
        assertEquals("Nothing else today. Next up: Standup, tomorrow at 10 AM.", Agenda.overview(listOf(gym, standupTomorrow), at(today, 21)))
        assertEquals("Nothing today. Next up: Standup, tomorrow at 10 AM.", Agenda.overview(listOf(standupTomorrow), at(today, 21)))
        assertEquals("Your calendar is clear for the next 7 days.", Agenda.overview(emptyList(), at(today, 21)))
        assertEquals("Nothing else today, and your calendar is clear for the next 7 days.", Agenda.overview(listOf(gym), at(today, 21)))
        assertTrue(Agenda.overview(saturday, twoPm).startsWith("Four more things today"))
    }

    @Test
    fun briefingAndHeadsUp() {
        assertEquals(dentist, Agenda.nextSoon(saturday, twoPm))
        assertEquals("Coming up at 4 PM: Dentist, at Square Hospital.", Agenda.briefing(dentist, twoPm))
        assertEquals("Coming up in 20 minutes: Dentist, at Square Hospital.", Agenda.briefing(dentist, at(today, 15, 40)))
        assertNull(Agenda.nextSoon(listOf(gym), at(today, 14, 59))) // more than 3 hours away
        assertNull(Agenda.nextSoon(listOf(birthday), twoPm)) // all-day events aren't "coming up"

        assertNull(Agenda.dueSoon(saturday, at(today, 15, 40)))
        assertEquals(dentist, Agenda.dueSoon(saturday, at(today, 15, 48)))
        assertEquals("Heads up: Dentist starts in 12 minutes, at Square Hospital.", Agenda.headsUp(dentist, at(today, 15, 48)))
        assertEquals("Heads up: Gym starts in a minute.", Agenda.headsUp(gym, at(today, 17, 59)))
    }

    @Test
    fun placesAreShortAndNeverLinks() {
        val meet = event("Weekly sync", at(today, 16), location = "https://meet.google.com/abc-defg-hij")
        assertEquals("Heads up: Weekly sync starts in 10 minutes.", Agenda.headsUp(meet, at(today, 15, 50)))
        val address = event("Viewing", at(today, 16), location = "House 12 Road 5 Block C Bashundhara Residential Area Dhaka")
        assertEquals("Heads up: Viewing starts in 10 minutes.", Agenda.headsUp(address, at(today, 15, 50)))
    }

    @Test
    fun whichDayYouMean() {
        assertEquals(today, Agenda.dayOf("today", today))
        assertEquals(today.plusDays(1), Agenda.dayOf("Tomorrow", today))
        assertEquals(today.plusDays(2), Agenda.dayOf("the day after tomorrow", today))
        assertEquals(today.plusDays(2), Agenda.dayOf("on monday", today))
        assertEquals(today, Agenda.dayOf("saturday", today)) // it's Saturday
        assertEquals(today.plusDays(7), Agenda.dayOf("next saturday", today))
        assertEquals(today.plusDays(5), Agenda.dayOf("thurs", today))
        assertEquals(LocalDate.of(2026, 12, 16), Agenda.dayOf("2026-12-16", today))
        assertNull(Agenda.dayOf("next", today))
        assertNull(Agenda.dayOf("this week", today))
        assertNull(Agenda.dayOf("monthly", today))
        assertNull(Agenda.dayOf(null, today))
    }

    @Test
    fun answerAsksThePhoneForTheRightTimes() {
        val asked = mutableListOf<Pair<LocalDateTime, LocalDateTime>>()
        val calendar = { from: LocalDateTime, to: LocalDateTime -> asked += from to to; emptyList<CalendarEvent>() }
        assertEquals("Nothing on your calendar tomorrow.", Agenda.answer("tomorrow", twoPm, calendar))
        assertEquals(today.plusDays(1).atStartOfDay() to today.plusDays(2).atStartOfDay(), asked.last())
        assertEquals("Your calendar is clear for the next 7 days.", Agenda.answer("next", twoPm, calendar))
        assertEquals(today.atStartOfDay() to twoPm.plusDays(7), asked.last())
        Agenda.answer(null, twoPm, calendar)
        assertEquals(today.atStartOfDay() to twoPm.plusDays(7), asked.last())
    }

    @Test
    fun theBriefingMentionsTheNextEvent() {
        val brief = Briefing.compose(BriefingInfo(now = twoPm, name = "Talha", nextEvent = dentist)).text
        assertEquals("Good afternoon, Talha. Coming up at 4 PM: Dentist, at Square Hospital.", brief)
    }

    @Test
    fun askingInWords() {
        fun parsed(text: String) = LocalParser.parse(text)
        assertEquals(Command.CheckCalendar("today"), parsed("What's on today?"))
        assertEquals(Command.CheckCalendar("tomorrow"), parsed("what's on my calendar tomorrow"))
        assertEquals(Command.CheckCalendar("tomorrow"), parsed("What's my schedule for tomorrow?"))
        assertEquals(Command.CheckCalendar("monday"), parsed("do I have anything on Monday"))
        assertEquals(Command.CheckCalendar("tomorrow"), parsed("am I free tomorrow"))
        assertEquals(Command.CheckCalendar("today"), parsed("any meetings today"))
        assertEquals(Command.CheckCalendar("next"), parsed("What's my next meeting?"))
        assertEquals(Command.CheckCalendar("next"), parsed("when is my next appointment"))
        assertEquals(Command.CheckCalendar("next"), parsed("what's next on my calendar"))
        assertEquals(Command.CheckCalendar(null), parsed("check my calendar"))
        assertEquals(Command.CheckCalendar(null), parsed("How's my day looking?"))
        // Still what they were.
        assertEquals(Command.TellDate, parsed("what's the date today"))
        assertEquals(Command.TellTime, parsed("what's the time"))
        assertNull(parsed("what's on"))

        // Offline, from the key words.
        assertEquals(Command.CheckCalendar("tomorrow"), LooseParser.parse("what time is my meeting tomorrow"))
        assertEquals(Command.CheckCalendar("next"), LooseParser.parse("so when is the next event"))
        assertEquals(Command.CheckCalendar("next friday"), LooseParser.parse("any appointments next friday"))
        assertTrue(LooseParser.parse("add a meeting tomorrow") !is Command.CheckCalendar)

        // From the AI.
        assertEquals(Command.CheckCalendar("2026-12-01"), Tools.toCommand("get_calendar", buildJsonObject { put("day", JsonPrimitive("2026-12-01")) }))
        assertEquals(Command.CheckCalendar(null), Tools.toCommand("get_calendar", buildJsonObject { }))
    }
}
