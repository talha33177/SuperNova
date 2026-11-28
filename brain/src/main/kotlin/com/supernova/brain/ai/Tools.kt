package com.supernova.brain.ai

import com.supernova.brain.Command
import com.supernova.brain.MediaAction
import com.supernova.brain.ReminderTime
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonArrayBuilder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** The phone actions the AI may ask for, in the OpenAI "tools" format, and how to read its requests. */
object Tools {

    val definitions: JsonArray = buildJsonArray {
        tool("call_contact", "Make a phone call to a contact.") {
            string("name", "The contact's name exactly as the user said it", required = true)
            integer("sim", "SIM slot 1 or 2, only if the user asked for one")
        }
        tool("media_control", "Control the music that is playing.") {
            string(
                "action",
                "What to do. restart plays the current song again from the beginning.",
                required = true,
                options = listOf("play", "pause", "next", "previous", "restart"),
            )
        }
        tool("play_music", "Play a song, artist, album or playlist.") {
            string("query", "What to play", required = true)
            string("app", "Music app, only if the user named one (for example Spotify)")
        }
        tool("set_volume", "Turn the volume up or down.") {
            string("direction", "up or down", required = true, options = listOf("up", "down"))
        }
        tool("read_messages", "Read the user's new messages aloud.")
        tool(
            "send_busy_reply",
            "Send the user's polite \"I'm riding, will text back later\" message to whoever sent the message just read. The phone reads it out and asks the user to confirm.",
        ) {
            string("note", "Anything extra the user wants to add, in their words, e.g. I'll call after 6")
        }
        tool("reply_to_message", "Reply to the most recent message the user received. The phone reads it back and asks to confirm.") {
            string("text", "The reply", required = true)
        }
        tool("send_text", "Send a text message to a contact.") {
            string("contact", "The contact's name exactly as the user said it", required = true)
            string("text", "The message", required = true)
        }
        tool("set_reminder", "Set a reminder. Give either minutes_from_now or time.") {
            string("text", "What to remind the user about", required = true)
            integer("minutes_from_now", "Minutes from now, for 'in 20 minutes'")
            string("time", "Clock time in 24-hour HH:MM format, for 'at 6 pm'")
        }
        tool("share_location", "Send the user's current location to a contact.") {
            string("contact", "The contact's name exactly as the user said it", required = true)
        }
        tool("get_weather", "Tell the weather: now and today, or the forecast for another day or the next 7 days.") {
            string("place", "A place name, only if the user named one; otherwise the user's current location")
            string("day", "Leave it out for now and today; tomorrow, a weekday like friday, YYYY-MM-DD, or week for the next 7 days")
        }
        tool(
            "web_search",
            "Search the web for anything you don't know for sure or that changes: news, sports scores, prices, " +
                "opening hours, people, places, events. The phone answers with what the web says.",
        ) {
            string("query", "What to search for, with the names, place and date that matter", required = true)
        }
        tool("set_timer", "Start a countdown timer.") {
            integer("minutes", "How many minutes", required = true)
        }
        tool("list_reminders", "Tell the user their upcoming reminders and timers.")
        tool("navigate", "Start turn-by-turn directions in Google Maps.") {
            string("place", "Where to, as the user said it (for example: home, the office, Gulshan 2)", required = true)
        }
        tool("stop_navigation", "Stop Google Maps directions (when the user says stop the navigation, or that they arrived).")
        tool("check_traffic", "Compare routes to a place with live traffic and say which is faster.") {
            string("place", "Where to, as the user said it", required = true)
        }
        tool("remember_fact", "Save a lasting fact about the user, to remember in future conversations.") {
            string("fact", "One short sentence in the user's words, for example: My office is in Gulshan", required = true)
        }
        tool("forget_fact", "Forget one saved fact about the user that's wrong, out of date, or that they asked you to forget.") {
            string("fact", "The saved fact, copied exactly from the list of what you know", required = true)
        }
        tool("cancel_reminders", "Cancel all the user's reminders and timers.")
        tool("read_notes", "Read the user's saved notes aloud.")
        tool("emergency", "The user is in danger or had an accident: alert their emergency contacts.")
        tool("call_back", "Call back whoever's call the user missed most recently.")
        tool("who_called", "Get the user's recent missed calls, to tell them who called.")
        tool(
            "recall",
            "Look back at earlier days: Nova's diary and past conversations. Use it when the user asks what they said, " +
                "did or planned before and it isn't in what you already know. Give a topic, or a day, or both.",
        ) {
            string("query", "A topic or name to look for, e.g. Karim or Cox's Bazar")
            string("date", "One day, as YYYY-MM-DD, e.g. for last Tuesday")
        }
        tool("save_note", "Save a short note for the user.") {
            string("text", "The note", required = true)
        }
        tool(
            "get_calendar",
            "Get the user's calendar (Samsung Calendar and every other calendar on the phone). Use it for what's on " +
                "today or tomorrow, their next meeting, or whether they're free.",
        ) {
            string("day", "today, tomorrow, next (only the next event), or one day as YYYY-MM-DD; leave it out for what's coming up")
        }
        tool("get_battery", "Tell the phone's battery level.")
    }

    fun toCommand(name: String, args: JsonObject): Command? = when (name) {
        "call_contact" -> args.text("name")?.let { Command.Call(it, args.int("sim")?.takeIf { sim -> sim == 1 || sim == 2 }) }
        "media_control" -> when (args.text("action")?.lowercase()) {
            "play" -> Command.Media(MediaAction.PLAY)
            "pause" -> Command.Media(MediaAction.PAUSE)
            "next" -> Command.Media(MediaAction.NEXT)
            "previous" -> Command.Media(MediaAction.PREVIOUS)
            "restart" -> Command.Media(MediaAction.RESTART)
            else -> null
        }
        "play_music" -> args.text("query")?.let { Command.PlayMusic(it, args.text("app")) }
        "set_volume" -> when (args.text("direction")?.lowercase()) {
            "up" -> Command.Volume(up = true)
            "down" -> Command.Volume(up = false)
            else -> null
        }
        "read_messages" -> Command.ReadMessages
        "reply_to_message" -> args.text("text")?.let { Command.Reply(it) }
        "send_busy_reply" -> Command.SendBusyReply(args.text("note"))
        "send_text" -> {
            val contact = args.text("contact")
            val text = args.text("text")
            if (contact != null && text != null) Command.SendText(contact, text) else null
        }
        "set_reminder" -> reminder(args)
        "set_timer" -> args.int("minutes")?.takeIf { it in 1..1440 }?.let { Command.SetTimer(it) }
        "list_reminders" -> Command.ListReminders
        "navigate" -> args.text("place")?.let { Command.Navigate(it) }
        "stop_navigation" -> Command.StopNavigation
        "check_traffic" -> args.text("place")?.let { Command.Traffic(it) }
        "remember_fact" -> args.text("fact")?.let { Command.Remember(it) }
        "forget_fact" -> args.text("fact")?.let { Command.ForgetFact(it) }
        "cancel_reminders" -> Command.CancelReminders
        "share_location" -> args.text("contact")?.let { Command.ShareLocation(it) }
        "get_weather" -> Command.Weather(args.text("place"), args.text("day")?.lowercase()?.takeUnless { it == "today" || it == "now" })
        "web_search" -> args.text("query")?.let { Command.WebSearch(it) }
        "save_note" -> args.text("text")?.let { Command.SaveNote(it) }
        "read_notes" -> Command.ReadNotes
        "cancel_reminder" -> args.text("about")?.let { Command.CancelReminder(it) }
        "emergency" -> Command.Sos
        "call_back" -> Command.CallBack
        "who_called" -> Command.WhoCalled
        "recall" -> Command.Recall(args.text("query"), args.text("date")).takeIf { it.query != null || it.date != null }
        "get_calendar" -> Command.CheckCalendar(args.text("day"))
        "get_battery" -> Command.TellBattery
        else -> null
    }

    private fun reminder(args: JsonObject): Command? {
        val text = args.text("text") ?: return null
        args.int("minutes_from_now")?.takeIf { it > 0 }?.let { return Command.SetReminder(ReminderTime.InMinutes(it), text) }
        val match = Regex("(\\d{1,2}):(\\d{2})").matchEntire(args.text("time") ?: return null) ?: return null
        val hour = match.groupValues[1].toInt()
        val minute = match.groupValues[2].toInt()
        if (hour !in 0..23 || minute !in 0..59) return null
        return Command.SetReminder(ReminderTime.AtClock(hour, minute, pm = hour >= 12), text)
    }

    private fun JsonObject.text(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.trim()?.toIntOrNull() }

    private class Parameters {
        val properties = linkedMapOf<String, JsonObject>()
        val required = mutableListOf<String>()

        fun string(name: String, description: String, required: Boolean = false, options: List<String>? = null) {
            properties[name] = buildJsonObject {
                // Optional values may come back empty (null); Groq rejects the call unless the schema allows that.
                if (required) put("type", "string") else put("type", JsonArray(listOf(JsonPrimitive("string"), JsonPrimitive("null"))))
                put("description", description)
                if (options != null) put("enum", JsonArray(options.map { JsonPrimitive(it) }))
            }
            if (required) this.required += name
        }

        fun integer(name: String, description: String, required: Boolean = false) {
            properties[name] = buildJsonObject {
                if (required) put("type", "integer") else put("type", JsonArray(listOf(JsonPrimitive("integer"), JsonPrimitive("null"))))
                put("description", description)
            }
            if (required) this.required += name
        }
    }

    private fun JsonArrayBuilder.tool(name: String, description: String, parameters: Parameters.() -> Unit = {}) {
        val p = Parameters().apply(parameters)
        addJsonObject {
            put("type", "function")
            putJsonObject("function") {
                put("name", name)
                put("description", description)
                putJsonObject("parameters") {
                    put("type", "object")
                    put("properties", JsonObject(p.properties))
                    if (p.required.isNotEmpty()) put("required", JsonArray(p.required.map { JsonPrimitive(it) }))
                }
            }
        }
    }
}
