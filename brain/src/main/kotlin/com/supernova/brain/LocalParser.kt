package com.supernova.brain

/**
 * Understands everyday commands without the AI: instant, offline and free.
 * Returns null when a sentence isn't a known command, so the AI gets it instead.
 */
object LocalParser {

    fun parse(sentence: String): Command? {
        val text = clean(sentence)
        if (text.isEmpty()) return null
        for (rule in rules) {
            val match = rule.regex.matchEntire(text) ?: continue
            rule.build(match)?.let { return it }
        }
        return null
    }

    /** Tidies the sentence: spacing, "p.m." to "pm", and polite words at the start and end. */
    internal fun clean(sentence: String): String {
        var text = sentence.replace('’', '\'').replace(Regex("\\s+"), " ").trim()
        text = text.replace(Regex("\\b([ap])\\.\\s?m\\b\\.?", RegexOption.IGNORE_CASE)) {
            "${it.groupValues[1].lowercase()}m"
        }
        text = text.trimEnd('.', '!', '?', ',', ' ')
        text = text.replace(fillerStart, "").replace(fillerEnd, "")
        return text.trim()
    }

    private class Rule(pattern: String, val build: (MatchResult) -> Command?) {
        val regex = Regex(pattern, RegexOption.IGNORE_CASE)
    }

    private const val WHAT = "what(?:'s| is|s)"
    private const val NAME = "(?<name>.+?)"
    private const val SIM = "(?: (?:on|with|using|from) sim ?(?<sim>1|2|one|two))?"
    private const val DURATION =
        "(?<amount>\\d+|an?|one|two|three|four|five|six|seven|eight|nine|ten|fifteen|twenty|twenty five|thirty|" +
            "forty|forty five|fifty|sixty|ninety|half an?) (?<unit>minutes?|mins?|hours?|hrs?)"
    private const val CLOCK = "(?<hour>\\d{1,2})(?:[:.](?<minute>\\d{2}))?(?: ?(?<ampm>am|pm))?(?: o'?clock)?"
    private const val CONNECTOR = "(?: (?:to|that|about))?"
    private const val CALENDAR = "(?:calendar|schedule|agenda)"
    private const val DAY = "(?<day>today|tonight|tomorrow|(?:the )?day after tomorrow|this (?:morning|afternoon|evening)|" +
        "(?:on )?(?:this |next )?(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday))"

    private val rules: List<Rule> = listOf(
        Rule("(?:cancel|never ?mind|forget it|nothing|no thanks|that's all|thats all)") { Command.Cancel },

        // Memory (before calls, so "call me Rafi" isn't a phone call)
        Rule("(?:say|pronounce) (?:my name|(?<word>[\\p{L}']+)) (?:as|like) (?<how>.+)") { m ->
            Command.Pronounce(m.named("word"), m.named("how") ?: return@Rule null)
        },
        Rule("my name is (?:pronounced|said) (?:as |like )?(?<how>.+)") { m -> Command.Pronounce(null, m.named("how") ?: return@Rule null) },
        Rule("(?:my name is|call me|i am called|i'm called|you can call me) (?<name>[\\p{L}' ]{2,30})") { m ->
            Command.Remember("My name is ${m.named("name")?.split(' ')?.joinToString(" ") { it.replaceFirstChar(Char::uppercaseChar) }}")
        },
        Rule("(?:please )?remember (?:that )?(?<text>(?:my|i|i'm|i am|i've|i have|i like|i love|i hate|we|our|ammu|abbu)\\b.+)") { m ->
            Command.Remember(m.named("text") ?: return@Rule null)
        },
        Rule("(?:please )?remember that (?<text>.+)") { m -> Command.Remember(m.named("text") ?: return@Rule null) },
        Rule("forget (?:that|what i (?:just )?(?:said|told you))") { Command.Forget(null) },
        Rule("forget (?:about |that )?(?<text>.+)") { m -> Command.Forget(m.named("text")) },
        Rule(
            "(?:(?:so |and )?(?:what(?:'s| is) my name|do you (?:know|remember) my name|(?:can you )?tell me my name|" +
                "say my name|who am i)(?: again)?)",
        ) { Command.WhatIsMyName },
        Rule("(?:what do you know about me|what do you remember(?: about me)?|who am i|tell me about myself|do you know who i am)") {
            Command.WhatDoYouKnow
        },

        // Music
        Rule("(?:play|resume|continue|unpause|start)(?: (?:the |some |my )?(?:music|songs?|it|playing|again))?") {
            Command.Media(MediaAction.PLAY)
        },
        Rule("(?:pause|stop)(?: (?:the )?(?:music|song|it|playing))?") { Command.Media(MediaAction.PAUSE) },
        Rule("(?:(?:play )?(?:the )?next(?: (?:song|track|one))?|skip(?: (?:this song|the song|this|it|song|track))?)") {
            Command.Media(MediaAction.NEXT)
        },
        Rule("(?:(?:play )?(?:the )?(?:previous|last)(?: (?:song|track|one))?|go back|back)") {
            Command.Media(MediaAction.PREVIOUS)
        },
        Rule("(?:$WHAT (?:this song|the song|playing|this)|(?:which|what) song is (?:this|playing|it))") {
            Command.Media(MediaAction.WHAT_IS_PLAYING)
        },
        Rule("play (?<query>.+?)(?: on (?<app>spotify|youtube music|youtube|yt music))?") { m ->
            val query = m.named("query") ?: return@Rule null
            // "Play music from the top" is a music control, not something to search for.
            if (controlWords.containsMatchIn(query)) return@Rule null
            Command.PlayMusic(query, m.named("app"))
        },
        Rule(
            "(?:volume up|louder|turn (?:it |the volume |the music )?up|(?:increase|raise) (?:the )?volume|" +
                "turn up (?:the )?(?:volume|music))",
        ) { Command.Volume(up = true) },
        Rule(
            "(?:volume down|quieter|softer|turn (?:it |the volume |the music )?down|(?:decrease|lower|reduce) (?:the )?volume|" +
                "turn down (?:the )?(?:volume|music))",
        ) { Command.Volume(up = false) },

        // Time, date, battery
        Rule("(?:$WHAT the time|what time is it|tell me the time|time|the time|current time)(?: now| right now)?") {
            Command.TellTime
        },
        Rule(
            "(?:(?:$WHAT )?(?:the |today'?s )?(?:date|day)(?: today)?|what (?:date|day) is (?:it|today)(?: today)?|" +
                "which day is (?:it|today))",
        ) { Command.TellDate },
        Rule(
            "(?:(?:$WHAT )?(?:my |the )?battery(?: level| percentage| status)?(?: left)?|" +
                "how much battery(?: do i have| is left)?(?: left)?)",
        ) { Command.TellBattery },

        // Messages
        Rule(
            "(?:(?:read|check)(?: out)?(?: my| the)?(?: new| latest| last)? (?:messages?|texts?|whatsapp(?: messages)?|sms)|" +
                "(?:any|do i have any|did i get any)(?: new)? (?:messages?|texts?)|who (?:texted|messaged) me)",
        ) { Command.ReadMessages },
        Rule(
            "(?:read (?:it|that|them|the message|it out|it to me|me the message)|what (?:does|did) (?:it|the message) say|" +
                "what did (?:he|she|they) (?:say|write|send))",
        ) { Command.ReadMessages },
        // The polite busy message, before the reply rules ("reply with the busy message" isn't a reply text).
        Rule(
            // "yes send my business": the recognizer often hears "busy message" as "business" (26 Nov 2026).
            "(?:(?:yes|yeah|yep|sure)[,\\s]+)?(?:just )?" +
                "(?:(?:send|give|use|reply with|respond with|reply|answer with)(?: (?:him|her|them|it))?(?: the| my| a| an)? " +
                "(?:busy|business|riding|away|auto(?:matic)?|auto ?reply|professional|polite|ai|bike)(?: (?:message|reply|text|response|msg|answer))?)",
        ) { Command.SendBusyReply() },
        Rule(
            "(?:tell|text|message|let) (?:him|her|them)(?: know)? (?:that )?(?:i(?:'m| am) )?(?:riding|driving|on (?:my|the) (?:bike|way|road)|busy|on the road)" +
                "(?: (?:right )?now)?(?:,? (?:and|but) (?<note>.+))?",
        ) { m -> Command.SendBusyReply(m.named("note")) },
        Rule("(?:reply|respond)(?: to (?:him|her|them|it|the message|that))?(?: (?:saying|with|that))? (?<text>.+)") { m ->
            Command.Reply(m.named("text") ?: return@Rule null)
        },
        Rule("tell (?:him|her|them) (?:that )?(?<text>.+)") { m -> Command.Reply(m.named("text") ?: return@Rule null) },
        Rule("(?:text|message|send (?:a )?(?:message|text|sms) to) $NAME (?:saying|that|to say) (?<text>.+)") { m ->
            Command.SendText(contactName(m) ?: return@Rule null, m.named("text") ?: return@Rule null)
        },

        // Calling back whoever called you, before the call rules ("call him back" isn't a contact called "him back").
        Rule("(?:call|ring|phone)(?: (?:him|her|them|that number|that person))? back(?: now)?") { Command.CallBack },
        Rule("(?:return|answer) (?:the|his|her|their|that|my) (?:last |missed )?call") { Command.CallBack },
        Rule("(?:call|ring) (?:the )?(?:last|missed) (?:caller|call|number)(?: back)?") { Command.CallBack },
        Rule("(?:call|phone|ring) $NAME back$SIM") { m -> call(m) },
        Rule(
            "(?:who (?:called|rang|phoned|was calling|tried to call)(?: me)?(?: (?:today|just now|earlier|before))?|" +
                "(?:(?:any|do i have any|did i (?:get|have|miss) any|read(?: me)?|check|tell me|what are)(?: my)? )?missed calls?|" +
                "did (?:anyone|anybody|someone|somebody) (?:call|ring)(?: me)?(?: (?:today|just now|earlier))?)",
        ) { Command.WhoCalled },

        // Calendar (the phone reads it: Samsung Calendar and any other calendar on the phone)
        Rule(
            "(?:(?:$WHAT|when(?:'s| is)) (?:my |the )?next|(?:my )?next) (?:event|meeting|appointment|thing)(?: on (?:my |the )?$CALENDAR)?|" +
                "$WHAT next on (?:my |the )?$CALENDAR",
        ) { Command.CheckCalendar("next") },
        Rule(
            "(?:$WHAT (?:on|happening|planned)|what do i have(?: on| planned)?|what have i got(?: on)?|" +
                "(?:do i have|have i got|is there) anything(?: on| planned)?|anything(?: on| planned)?|am i (?:free|busy))" +
                "(?: (?:on |in )?(?:my |the )?$CALENDAR)?(?: for)? $DAY",
        ) { m -> calendar(m) },
        Rule("(?:(?:$WHAT|check|read|open|tell me|show me)(?: me)? )?(?:my |the )?$CALENDAR(?: for| like)?(?: $DAY)?(?: like)?") { m -> calendar(m) },
        Rule(
            "(?:$WHAT on (?:my |the )?$CALENDAR|what do i have (?:coming up|planned)|how(?:'s| is| does) my day(?: looking| look)?(?: like)?|" +
                "what does my day look like|$WHAT my day like)(?: $DAY)?",
        ) { m -> calendar(m) },
        Rule(
            "(?:do i have|have i got|are there|is there|any)(?: any)? (?:meetings?|events?|appointments?|plans)" +
                "(?: on| planned| coming up)?(?: (?:for )?$DAY)?",
        ) { m -> calendar(m) },

        // Calls
        Rule("(?:call|phone|ring|dial)(?: up)? $NAME$SIM") { m -> call(m) },
        Rule("give $NAME a (?:call|ring)$SIM") { m -> call(m) },
        Rule("make a call to $NAME$SIM") { m -> call(m) },

        // Reminders and timers
        Rule("(?:(?:set|start|put)(?: a| the| me a)? )?timer (?:for )?$DURATION") { m -> timer(m) },
        Rule("(?:(?:set|start|put)(?: a| the| me a)? )?$DURATION timer") { m -> timer(m) },
        Rule(
            "(?:(?:what are|read|list|tell me|check)(?: all)? my reminders|(?:do i have|any)(?: any)? reminders(?: today| set)?|" +
                "my reminders|reminders)",
        ) { Command.ListReminders },
        Rule("(?:(?:cancel|delete|remove|clear|stop)(?: all)?(?: of)?(?: my| the)? (?:reminders?|timers?|alarms?))") {
            Command.CancelReminders
        },
        Rule("(?:cancel|delete|remove)(?: the| my)? reminder (?:about|to|for) (?<text>.+)") { m ->
            Command.CancelReminder(m.named("text") ?: return@Rule null)
        },
        Rule("(?:cancel|delete|remove)(?: the| my)? (?<text>.+?) reminder") { m -> Command.CancelReminder(m.named("text") ?: return@Rule null) },

        // Notes
        Rule("(?:(?:read|what are|tell me|check|what's in)(?: all)? my notes|my notes|any notes|what did i note(?: down)?)") {
            Command.ReadNotes
        },
        Rule("(?:delete|clear|remove|erase)(?: all)?(?: of)? my notes") { Command.DeleteNotes },

        // Emergencies
        Rule(
            "(?:sos|emergency|it's an emergency|this is an emergency|help me|i need help|call for help|" +
                "i(?:'ve| have)? (?:had|been in) an accident|accident|i(?:'m| am) hurt|i fell)",
        ) { Command.Sos },
        Rule("(?:add|make|set|save) $NAME as (?:my |an )?emergency contact") { m ->
            Command.AddEmergencyContact(contactName(m) ?: return@Rule null)
        },
        Rule("(?:set|make) my emergency contact (?:to |as )?$NAME") { m ->
            Command.AddEmergencyContact(contactName(m) ?: return@Rule null)
        },
        Rule("(?:remind me|set a reminder) (?:in|after) $DURATION$CONNECTOR (?<text>.+)") { m -> reminderIn(m) },
        Rule("(?:remind me|set a reminder)$CONNECTOR (?<text>.+?) (?:in|after) $DURATION") { m -> reminderIn(m) },
        Rule("(?:remind me|set a reminder) (?:at|for) $CLOCK$CONNECTOR (?<text>.+)") { m -> reminderAt(m) },
        Rule("(?:remind me|set a reminder)$CONNECTOR (?<text>.+?) at $CLOCK") { m -> reminderAt(m) },

        // Location
        Rule("(?:send|share)(?: my)?(?: current)? location (?:to|with) $NAME") { m ->
            Command.ShareLocation(contactName(m) ?: return@Rule null)
        },
        Rule("(?:send|share) $NAME my(?: current)? location") { m ->
            Command.ShareLocation(contactName(m) ?: return@Rule null)
        },

        // Directions and traffic (stopping first, so "stop the navigation to Gulshan" isn't a new route)
        Rule(
            "(?:(?:stop|end|exit|close|cancel|quit|turn off|shut down)(?: the)?(?: google)? (?:navigation|maps?|directions|route|gps)(?: .*)?|" +
                "(?:stop|end) navigating|i(?:'m| am) (?:here|there)|we(?:'re| are) here|i(?:'ve| have) arrived)",
        ) { Command.StopNavigation },
        Rule(
            "(?:(?:how(?:'s| is) the |what(?:'s| is) the |check (?:the )?|any )?traffic(?: like)?(?: (?:to|towards|for|on the way to|going to) (?<place>.+))|" +
                "which (?:route|way|road) (?:is (?:better|faster|best) |should i take )?(?:to|for) (?<place2>.+)|" +
                "(?:what(?:'s| is) the )?(?:best|fastest|quickest) (?:route|way|road) to (?<place3>.+)|" +
                "how long (?:will it take |does it take |to get )?(?:to get |to go |to ride )?to (?<place4>.+))",
        ) { m ->
            val place = m.named("place") ?: m.named("place2") ?: m.named("place3") ?: m.named("place4") ?: return@Rule null
            Command.Traffic(place.removePrefix("the ").trim())
        },
        Rule(
            "(?:(?:take|get|guide) me|navigate|directions|give me directions|start (?:navigation|directions)|let's go|lets go|" +
                "show me the way|how do i get|ride|drive) (?:to|towards|for) (?<place>.+)",
        ) { m -> Command.Navigate(m.named("place")?.removePrefix("the ")?.trim() ?: return@Rule null) },
        Rule("(?:take me|navigate|let's go|lets go|go) (?<place>home)") { m -> Command.Navigate("home") },

        // Weather: now and today, one day ("tomorrow", "on Friday"), or the week
        Rule(
            "(?:$WHAT the )?(?:weather|forecast|weather forecast)(?: like)?(?: going to be(?: like)?)?(?: ${weatherDay("day")}| now| outside)?" +
                "(?: in (?<place>.+?))?(?: ${weatherDay("day2")}| now)?",
        ) { m -> weather(m) },
        Rule("how(?:'s| is| will) the weather(?: be)?(?: ${weatherDay("day")}| outside| now)?(?: in (?<place>.+?))?(?: ${weatherDay("day2")})?") { m ->
            weather(m)
        },
        Rule("what will the weather be(?: like)?(?: ${weatherDay("day")})?(?: in (?<place>.+?))?(?: ${weatherDay("day2")})?") { m -> weather(m) },
        Rule("(?:$WHAT )?(?:the )?${weatherDay("day")}(?:'s|s)? (?:weather|forecast)(?: like)?(?: in (?<place>.+?))?") { m -> weather(m) },
        Rule(
            "(?:is it|will it|is there)(?: going to)? (?:rain(?:ing)?|be (?:a )?(?:hot|cold|warm|warmer|colder|cooler|hotter|sunny|cloudy|rainy|windy)(?: day)?)" +
                "(?: ${weatherDay("day")})?(?: in (?<place>.+?))?(?: ${weatherDay("day2")})?",
        ) { m -> weather(m) },

        // Searching the web ("look up the weather in Dhaka" is still the weather). Longest phrases first.
        Rule(
            "(?:search the (?:web|internet|net) for|search (?:on )?google for|search online for|do a (?:google )?search for|search for|" +
                // At least 6 letters, so a pause after "search for the" doesn't end the listening as a full request.
                "search|google|look up|find out|check online)(?: about| for| on)? (?<query>.{6,})",
        ) { m ->
            val query = m.named("query") ?: return@Rule null
            LooseParser.parseConfident(query) ?: Command.WebSearch(query)
        },

        // Notes
        Rule("(?:take|make|save|add) a note(?: that)?:? (?<text>.+)") { m -> Command.SaveNote(m.named("text") ?: return@Rule null) },
        Rule("note(?: that)?:? (?<text>.+)") { m -> Command.SaveNote(m.named("text") ?: return@Rule null) },
    )

    private val fillerStart = Regex(
        "^(?:(?:please|can you please|could you please|can you|could you|would you|will you|i want you to|" +
            "i want to|i'd like to|i would like to|just|ok|okay|no|i said|i am saying|i'm saying|i asked|i mean)[,\\s]+)+",
        RegexOption.IGNORE_CASE,
    )
    private val controlWords = Regex(
        "\\b(?:top|beginning|from the start|again|over|next|previous|louder|quieter|volume)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val fillerEnd =Regex("(?:[,\\s]+(?:please|for me))+$", RegexOption.IGNORE_CASE)

    private val pronouns = setOf("him", "her", "them", "it", "me", "back", "him back", "her back", "them back", "me back")
    private val otherApp = Regex(".* on (?:whatsapp|messenger|imo|viber|telegram|skype|video)", RegexOption.IGNORE_CASE)
    private val leadingArticle = Regex("^(?:the|my) ", RegexOption.IGNORE_CASE)

    private val numbers = mapOf(
        "a" to 1, "an" to 1, "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6,
        "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10, "fifteen" to 15, "twenty" to 20, "twenty five" to 25,
        "thirty" to 30, "forty" to 40, "forty five" to 45, "fifty" to 50, "sixty" to 60, "ninety" to 90,
    )

    private fun MatchResult.named(group: String): String? =
        groups[group]?.value?.trim()?.takeIf { it.isNotEmpty() }

    /** The contact name, or null for "him", "back" and calls meant for other apps (left to the AI). */
    private fun contactName(m: MatchResult): String? {
        val name = m.named("name")?.replace(leadingArticle, "") ?: return null
        if (name.lowercase() in pronouns || otherApp.matches(name)) return null
        return name
    }

    private fun call(m: MatchResult): Command? {
        val name = contactName(m) ?: return null
        val sim = when (m.named("sim")?.lowercase()) {
            "1", "one" -> 1
            "2", "two" -> 2
            else -> null
        }
        return Command.Call(name, sim)
    }

    /** A day for the weather, as a named group: "tomorrow", "on Friday", "for the week", "the next 7 days". */
    private fun weatherDay(group: String) =
        "(?:for |on )?(?<$group>today|tonight|tomorrow|(?:the )?day after tomorrow|this week|next week|the week|this weekend|the weekend|" +
            "(?:the )?next (?:few|couple of|7|seven) days|(?:this |next )?(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday))"

    /** The weather command: "today" and "tonight" are just today; any week or "days" phrase is the week. */
    private fun weather(m: MatchResult): Command {
        val day = (m.named("day") ?: m.named("day2"))?.lowercase()?.takeUnless { it == "today" || it == "tonight" }
        val week = day != null && Regex("\\b(?:week|weekend|days)\\b").containsMatchIn(day)
        return Command.Weather(m.named("place"), if (week) "week" else day)
    }

    /** A calendar question about the day it names ("on Monday" becomes "monday"), or what's coming up. */
    private fun calendar(m: MatchResult): Command = Command.CheckCalendar(m.named("day")?.lowercase()?.removePrefix("on "))

    private fun timer(m: MatchResult): Command? =
        durationMinutes(m.named("amount") ?: return null, m.named("unit") ?: return null)?.let { Command.SetTimer(it) }

    private fun reminderIn(m: MatchResult): Command? {
        val text = m.named("text") ?: return null
        val minutes = durationMinutes(m.named("amount") ?: return null, m.named("unit") ?: return null) ?: return null
        return Command.SetReminder(ReminderTime.InMinutes(minutes), text)
    }

    private fun durationMinutes(amount: String, unit: String): Int? {
        val hours = unit.lowercase().startsWith("h")
        val a = amount.lowercase()
        if (a.startsWith("half")) return if (hours) 30 else null
        val n = a.toIntOrNull() ?: numbers[a] ?: return null
        return if (hours) n * 60 else n
    }

    private fun reminderAt(m: MatchResult): Command? {
        val text = m.named("text") ?: return null
        val hour = m.named("hour")?.toIntOrNull() ?: return null
        val minute = m.named("minute")?.toIntOrNull() ?: 0
        if (hour !in 0..23 || minute !in 0..59) return null
        val pm = when (m.named("ampm")?.lowercase()) {
            "pm" -> true
            "am" -> false
            else -> null
        }
        return Command.SetReminder(ReminderTime.AtClock(hour, minute, pm), text)
    }
}
