package com.supernova.brain

/**
 * Understands requests by their key words, wherever they are in the sentence, for when the AI
 * can't be reached (no internet, or no AI key). "Play music from the top of the track",
 * "can you make the song a bit louder" and "I want to call my mom right now" all work, although
 * none of them is an exact phrase [LocalParser] knows.
 *
 * It's looser than [LocalParser], so it only runs once the exact rules and the AI have had their
 * chance: online, the AI understands general questions far better than key words can.
 */
object LooseParser {

    /**
     * Only the requests whose key words can't mean anything else ("tell me about the weather today",
     * "skip this song", "battery"), so Nova handles them instantly even when the AI is available.
     */
    fun parseConfident(sentence: String): Command? = parse(sentence)?.takeIf {
        it is Command.Weather || it == Command.TellBattery || it == Command.TellDate || it == Command.ReadMessages ||
            it is Command.Volume || (it is Command.Media && it.action in setOf(MediaAction.NEXT, MediaAction.PREVIOUS, MediaAction.PAUSE, MediaAction.RESTART))
    }

    fun parse(sentence: String): Command? {
        val text = normalize(sentence)
        if (text.isEmpty()) return null
        val words = text.split(' ').toSet()
        fun has(vararg options: String) = options.any { it in words }
        fun says(vararg phrases: String) = phrases.any { Regex("\\b${Regex.escape(it)}\\b").containsMatchIn(text) }
        val aboutMusic = has("music", "song", "songs", "track", "tracks", "playlist", "album", "audio", "gaan")

        return when {
            says("never mind", "forget it", "cancel that", "cancel it") || text == "cancel" -> Command.Cancel

            // Volume
            says("louder", "volume up", "turn it up", "turn up", "can't hear", "cannot hear", "too quiet", "too low") ||
                (has("volume", "sound") && has("up", "increase", "raise", "more", "higher", "max", "full")) ->
                Command.Volume(up = true)
            says("quieter", "softer", "volume down", "turn it down", "turn down", "too loud") ||
                (has("volume", "sound") && has("down", "lower", "less", "decrease", "reduce", "low")) ->
                Command.Volume(up = false)

            // Information. The calendar comes before the time and date: "what time is my meeting?"
            has("calendar", "schedule", "agenda", "meeting", "meetings", "appointment", "appointments", "event", "events") &&
                !has("add", "create", "make", "set", "book", "new", "put", "move", "cancel", "delete", "remind", "reminder", "call", "text", "message", "tell") ->
                Command.CheckCalendar(day(text, words))
            has("battery", "charge", "charging") -> Command.TellBattery
            has("weather", "rain", "raining", "forecast", "temperature", "umbrella", "raincoat", "sunny", "cloudy") ||
                (has("warmer", "colder", "hotter", "cooler") && day(text, words) != null) -> weather(text, words)
            has("time") && has("what", "what's", "whats", "tell", "current", "now", "is") && !has("remind") -> Command.TellTime
            has("date") || says("what day", "which day", "day is it", "day today") -> Command.TellDate
            has("messages", "message", "texts", "sms", "whatsapp") && has("read", "any", "new", "check", "got", "have", "who") ->
                Command.ReadMessages

            // Music
            has("restart", "replay") ||
                (
                    says("from the top", "from the beginning", "from the start", "start over", "over again", "again", "once more", "one more time") &&
                        (aboutMusic || has("play", "start", "it", "this"))
                    ) -> Command.Media(MediaAction.RESTART)
            has("next", "skip") || says("another song", "different song", "change the song", "change song", "change this song", "change the track") ->
                Command.Media(MediaAction.NEXT)
            has("previous") || says("last song", "song before", "go back", "previous one", "back to the last") ->
                Command.Media(MediaAction.PREVIOUS)
            has("what", "what's", "whats", "which", "who") && (aboutMusic || has("playing")) && !has("play") ->
                Command.Media(MediaAction.WHAT_IS_PLAYING)
            has("pause", "mute") || says("shut up", "be quiet") || (has("stop") && (aboutMusic || words.size <= 3)) ->
                Command.Media(MediaAction.PAUSE)
            (has("play", "resume", "continue", "unpause") && (aboutMusic || words.size <= 3 || has("something", "anything"))) ||
                says("music on", "turn on the music", "put on some music", "put some music on", "start the music", "want to listen", "want music") ->
                Command.Media(MediaAction.PLAY)

            // Calls: the words left over after the call words are the name.
            has("call", "ring", "dial") -> callName(text)?.let { Command.Call(it) }

            else -> null
        }
    }

    /** The day a calendar question is about, in the words [Agenda.dayOf] reads; null for what's coming up. */
    private fun day(text: String, words: Set<String>): String? {
        val weekday = listOf("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday").firstOrNull { it in words }
        return when {
            "day after tomorrow" in text -> "day after tomorrow"
            "tomorrow" in words -> "tomorrow"
            "today" in words || "tonight" in words -> "today"
            weekday != null -> if ("next" in words) "next $weekday" else weekday
            "next" in words -> "next"
            else -> null
        }
    }

    /** The weather where you are or in a place, for now and today, one day ("tomorrow", "friday") or the week. */
    private fun weather(text: String, words: Set<String>): Command {
        val week = weekWords.containsMatchIn(text)
        val day = if (week) "week" else day(text, words)?.takeUnless { it == "today" || it == "next" }
        // The place is what's left after "in", "at" or "for" once the day words are gone ("for tomorrow in sylhet").
        val withoutDays = text.replace(dayWords, " ").replace(Regex("\\s+"), " ").trim()
        val place = weatherPlace.find(withoutDays)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }
        return Command.Weather(place?.let(::titleCase), day)
    }

    private val weekWords = Regex("\\b(?:this week|next week|the week|weekend|next (?:few|7|seven|couple of) days|coming days)\\b")
    private val dayWords = Regex(
        "\\b(?:for |on )?(?:the )?(?:day after tomorrow|tomorrow|today|tonight|this week|next week|week|weekend|" +
            "next (?:few|7|seven|couple of) days|coming days|(?:next |this )?(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday))\\b",
    )

    private val weatherPlace = Regex("\\b(?:in|at|for) ([a-z' ]+?)(?: today| tomorrow| now| right now| like| this week| next week)?$")

    private val notAName = setOf(
        "call", "calling", "ring", "dial", "phone", "make", "give", "a", "an", "the", "to", "please", "can", "could",
        "you", "would", "will", "i", "want", "wanna", "need", "my", "me", "up", "quick", "quickly", "now", "right",
        "for", "nova", "hey", "just", "ok", "okay", "lets", "let's", "contact", "number", "do", "it", "go", "ahead",
        "and", "him", "her", "them", "back", "on", "mobile", "a call",
    )

    private fun callName(text: String): String? {
        val name = text.split(' ').filterNot { it in notAName }.joinToString(" ")
        return name.takeIf { it.isNotBlank() }?.let(::titleCase)
    }

    private fun titleCase(text: String) = text.split(' ').joinToString(" ") { it.replaceFirstChar(Char::uppercaseChar) }

    private fun normalize(sentence: String): String =
        sentence.lowercase().replace('’', '\'').replace(Regex("[^a-z0-9' ]"), " ").replace(Regex("\\s+"), " ").trim()
}
