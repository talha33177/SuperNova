package com.supernova.brain

/** Something Nova should do on the phone. The brain decides; the app carries it out. */
sealed interface Command {
    /** [number] is filled in once the contact has been found. */
    data class Call(val contact: String, val sim: Int? = null, val number: String? = null) : Command
    data class Media(val action: MediaAction) : Command
    data class PlayMusic(val query: String, val app: String? = null) : Command
    data class Volume(val up: Boolean) : Command
    data object TellTime : Command
    data object TellDate : Command
    data object TellBattery : Command
    data object ReadMessages : Command
    /** Reply to the most recent message. */
    data class Reply(val text: String) : Command

    /** "Tell them I'm riding": the polite busy message (see BusyMessage), plus anything you added. */
    data class SendBusyReply(val note: String? = null) : Command
    data class SendText(val contact: String, val text: String, val number: String? = null) : Command
    data class SetReminder(val time: ReminderTime, val text: String) : Command
    data class SetTimer(val minutes: Int) : Command
    data object ListReminders : Command

    /** Cancels all reminders and timers. */
    data object CancelReminders : Command
    data class ShareLocation(val contact: String, val number: String? = null) : Command
    /**
     * The weather where you are, or in [place]: now and today, or for one [day] ("tomorrow", a weekday,
     * YYYY-MM-DD) or the week ("week"). See WeatherWords.forDay.
     */
    data class Weather(val place: String? = null, val day: String? = null) : Command

    /** "Search for …", or a question only the web can answer (news, scores, prices): see search.WebSearch. */
    data class WebSearch(val query: String) : Command

    /** "Take me to Gulshan": turn-by-turn directions in Google Maps. */
    data class Navigate(val place: String) : Command

    /** "Stop the navigation": ends Google Maps directions. */
    data object StopNavigation : Command

    /** "How's the traffic to Uttara?": compares routes with live traffic. */
    data class Traffic(val place: String) : Command
    data class SaveNote(val text: String) : Command
    data object ReadNotes : Command
    data object DeleteNotes : Command

    /** "Cancel the fuel reminder": the one reminder whose text mentions [about]. */
    data class CancelReminder(val about: String) : Command

    /** "Add Ammu as my emergency contact". */
    data class AddEmergencyContact(val contact: String, val number: String? = null) : Command

    /** "Emergency!": texts your location to your emergency contacts and calls the first one. */
    data object Sos : Command

    /** "Call them back": whoever's call you missed last. */
    data object CallBack : Command

    /** "Who called?": your recent missed calls. */
    data object WhoCalled : Command

    /**
     * Looking back at earlier days (the diary and old conversations): about a topic ([query], "Karim"), or
     * on one day ([date], YYYY-MM-DD). The phone has them, so the phone answers.
     */
    data class Recall(val query: String? = null, val date: String? = null) : Command

    /**
     * "What's on today?", "Anything tomorrow?", "What's my next meeting?": your calendar for one [day] (today,
     * tomorrow, a weekday or YYYY-MM-DD; see Agenda.dayOf), or what's next when it's null. The phone answers.
     */
    data class CheckCalendar(val day: String? = null) : Command
    data object Cancel : Command

    // Memory
    data class Remember(val fact: String) : Command

    /** Forget facts mentioning [about], or the last one when null ("forget that"). */
    data class Forget(val about: String?) : Command

    /**
     * The AI forgets one saved fact that's wrong or out of date, quoted from what Nova knows. Unlike
     * [Forget] it only removes that one fact, so correcting "office hours" keeps "My office is in Gulshan".
     */
    data class ForgetFact(val fact: String) : Command
    data object WhatDoYouKnow : Command
    data object WhatIsMyName : Command

    /** "Say my name as Raafee": [word] null means your name. */
    data class Pronounce(val word: String?, val said: String) : Command
}

/** [RESTART] plays the current song again from the beginning. */
enum class MediaAction { PLAY, PAUSE, NEXT, PREVIOUS, RESTART, WHAT_IS_PLAYING }

sealed interface ReminderTime {
    /** "in 20 minutes" */
    data class InMinutes(val minutes: Int) : ReminderTime

    /** A clock time as spoken: "at 6", "at 6 pm", "at 18:30". [pm] is null when it wasn't said. */
    data class AtClock(val hour: Int, val minute: Int, val pm: Boolean? = null) : ReminderTime

    /** A worked-out time on the 24-hour clock, today ([dayOffset] 0) or tomorrow (1). */
    data class At(val hour: Int, val minute: Int, val dayOffset: Int = 0) : ReminderTime
}
