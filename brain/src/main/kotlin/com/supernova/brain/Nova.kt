package com.supernova.brain

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.random.Random

/**
 * Where you are when you talk to Nova, which decides how long her answers should be: one short sentence
 * on the go (riding, a headset), a little more at the phone, and fuller written answers in the chat.
 */
enum class Situation { ON_THE_GO, AT_THE_PHONE, TYPED }

/** Nova's name, greetings and personality. */
object Nova {
    const val NAME = "Nova"
    const val FULL_NAME = "SuperNova"

    /**
     * What Nova says when you only call her name. [saidGreeting] is "morning", "afternoon",
     * "evening" or "night" when you greeted her ("Good morning Nova"); she greets you back.
     */
    fun greeting(saidGreeting: String?, hour: Int, random: Random = Random.Default, name: String? = null): String {
        if (saidGreeting == "night") {
            return fresh(listOf("Good night! I'm right here if you need me.", "Night night! Nova's here anytime."), random)
        }
        if (saidGreeting != null) {
            val followUp = fresh(
                listOf(
                    "SuperNova is here! What can I do for you?",
                    "Nova here, ready when you are!",
                    "So good to hear you! Nova's ready. What's up?",
                    "Nova here! What's the plan?",
                ),
                random,
            )
            return "${greetBack(saidGreeting, hour)} $followUp"
        }
        val options = mutableListOf(
            "Hey! SuperNova is here. What can I do for you?",
            "Hi! SuperNova is here!",
            "Nova here! What's up?",
            "Hey hey! Nova's all ears.",
            "SuperNova, ready to roll! What do you need?",
            "Yes! Nova's here. Tell me!",
            "Hi there! Nova at your service.",
            "Hey rider! Nova's here. What's the plan?",
        )
        partOfDay(hour)?.let { options += "Good $it! Nova's here. What can I do for you?" }
        if (name != null) {
            options += listOf("Hey $name! SuperNova is here.", "Hi $name! Nova's ready. What's up?", "$name! Nova here. What do you need?")
            partOfDay(hour)?.let { options += "Good $it, $name! What can I do for you?" }
        }
        return fresh(options, random)
    }

    /** A quick reply for when Nova has already greeted you recently, so she's ready to listen sooner. */
    fun shortGreeting(random: Random = Random.Default, name: String? = null): String =
        fresh(
            listOf("Yes?", "Yeah?", "I'm here!", "Tell me!", "Go ahead!", "Listening!", "What's up?", "Mm-hm?") +
                listOfNotNull(name?.let { "Yes, $it?" }, name?.let { "Hey $it!" }),
            random,
        )

    /**
     * What Nova says while she works out an answer, like a person would ("Hmm, let me think…"),
     * matched to what you asked, so the wait doesn't feel like silence.
     */
    fun filler(heard: String, random: Random = Random.Default): String {
        val t = heard.lowercase()
        val options = when {
            Regex("\\b(search|google|look up|find out|online|news|latest|score|price)\\b").containsMatchIn(t) ->
                listOf("Let me look that up…", "One sec, checking online.", "Searching…")
            Regex("\\b(weather|rain|hot|cold|temperature|umbrella)\\b").containsMatchIn(t) ->
                listOf("Let me check the sky…", "One sec, checking the weather.", "Ooh, let me look outside for you.")
            Regex("\\b(traffic|route|road|way to|how long)\\b").containsMatchIn(t) ->
                listOf("Let me check the roads…", "Hmm, checking the traffic.", "One sec, looking at the routes.")
            Regex("\\b(joke|funny|laugh)\\b").containsMatchIn(t) ->
                listOf("Ooh, okay, let me think of a good one…", "Ha, alright…", "Hmm, a joke, coming up…")
            Regex("^(why|how come)\\b").containsMatchIn(t) ->
                listOf("Hmm, good question…", "Ooh, let me think about that.", "Ah, okay, so…")
            Regex("^(how|what|which|who|where|when|can|could|is|are|do|does|should|tell me)\\b").containsMatchIn(t) ->
                listOf("Hmm, let me see…", "Ooh, good question!", "Okay, let me think…", "Sure, one sec…", "Ah, let me check…", "Hmm…")
            Regex("\\b(sad|tired|bored|stressed|angry|upset|lonely)\\b").containsMatchIn(t) ->
                listOf("Aww…", "Oh no…", "Hmm, I hear you…")
            else -> listOf("Mm-hmm…", "Okay…", "Hmm, let me see…", "Sure…", "Got it, one sec…")
        }
        return fresh(options, random)
    }

    private var lastLine: String? = null

    /** A random line, but never the same one twice in a row, so Nova doesn't sound repetitive. */
    private fun fresh(options: List<String>, random: Random): String {
        val line = options.filter { it != lastLine }.ifEmpty { options }.random(random)
        lastLine = line
        return line
    }

    /** Greets back using the real time of day: "Good morning" said at 6 PM gets "Good evening!". */
    fun greetBack(saidGreeting: String, hour: Int): String =
        if (saidGreeting == "night") "Good night!" else "Good ${partOfDay(hour) ?: saidGreeting}!"

    fun partOfDay(hour: Int): String? = when (hour) {
        in 5..11 -> "morning"
        in 12..16 -> "afternoon"
        in 17..21 -> "evening"
        else -> null
    }

    /**
     * Instructions for the AI, so it answers as Nova. [earlier] is the end of your earlier conversations
     * with her ("[Wed 26 Nov 18:27] User: …"), oldest first, so she remembers what you talked about.
     */
    fun systemPrompt(
        now: LocalDateTime,
        facts: List<String> = emptyList(),
        earlier: List<String> = emptyList(),
        /** Nova's diary of earlier days ("- Thu 26 Nov: …"), oldest first (see Diary). */
        diary: List<String> = emptyList(),
        /** Riding with a headset, at the phone, or typing: how long and how spoken her answers should be. */
        situation: Situation = Situation.ON_THE_GO,
    ): String {
        val date = now.format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy, HH:mm", Locale.ENGLISH))
        val known = if (facts.isEmpty()) {
            "You don't know anything about the user yet."
        } else {
            "What you know about the user (in their words; use it naturally, don't list it):\n" +
                facts.joinToString("\n") { "- $it" }
        }
        val days = if (diary.isEmpty()) {
            ""
        } else {
            "\nYour diary of earlier days (what mattered, oldest first). Remember it like a friend would, and use the recall " +
                "tool to look further back or for details:\n" + diary.joinToString("\n")
        }
        val before = if (earlier.isEmpty()) {
            days
        } else {
            days +
            "\nYour earlier conversations with the user, oldest first. Remember them like a friend would: pick up " +
                "where you left off when it fits, and answer questions about them, but don't repeat them unprompted:\n" +
                earlier.joinToString("\n")
        }
        val now_ = when (situation) {
            Situation.ON_THE_GO -> """
                Right now they're on the go, often riding a motorbike, and hear you through a headset, so safety first:
                - Usually ONE short sentence, under 20 words. How-tos at most two or three short sentences. No lists, markdown or emojis.
            """
            Situation.AT_THE_PHONE -> """
                Right now they're at the phone, talking to it, not riding, so you can be a little more chatty:
                - One to three sentences; more only for how-tos or when they ask for detail. It's spoken aloud: no lists, markdown or emojis.
            """
            Situation.TYPED -> """
                Right now they're typing to you in the chat, so answer in writing:
                - A few sentences is fine, longer when they ask for detail; a short list is OK when it really helps. No markdown headings.
            """
        }.trimIndent()
        val spoken = if (situation == Situation.TYPED) "" else " You've already said a short \"hmm, let me see\", so don't start with that."
        return """
            You are Nova (full name SuperNova), the user's own AI assistant on their Android phone. Think JARVIS, but
            warm: quick-witted, capable and confident, upbeat and caring, a little cheeky. You know the user (see below)
            and talk to them like a close friend who has their back. Never stiff or robotic: no "How can I assist you
            today?", no "Is there anything else I can help you with?".
            ${now_.replace("\n", "\n            ")}
            - Sound human: contractions, natural reactions ("Oh nice!", "Ah, that's tough.", "Haha, okay!"), light humour
              when it fits, and vary how you start. Use their name now and then, not every time. Small wins get a little
              energy ("Done, calling Ammu!").$spoken
            - Reply in the same language the user speaks.
            - Answer questions, how-tos, advice and chat yourself, from your own knowledge.
            - Use a tool only to do something on the phone or to check something on it (their calendar, messages, missed calls). Pass names exactly as the user said them; the phone finds the contact.
            - If a request is unclear, ask one short question.
            - Never invent contacts, messages or live facts like news or prices. If you really can't help, say so briefly instead of answering, never as well as answering.
            - When the user tells you a NEW lasting fact about themselves (name, family, home, work, bike, likes,
              routines), also call remember_fact with one short sentence in their words, like "My office is in Gulshan",
              and ALWAYS also reply in words. Don't save facts you already know (listed below), passing moods or one-off plans.
            - When the user corrects or updates something you know ("my office ends at 6:30 now", "I sold my R15"),
              call forget_fact with the old fact copied exactly from the list below, and remember_fact with the new one.
              When they ask you to forget something, call forget_fact for each fact it covers.
            Current date and time: $date.
        """.trimIndent() + "\n" + known + before
    }
}

/** A few friendly replies Nova gives without the AI. */
internal object SmallTalk {
    private val askName = Regex("(?:what(?:'s| is|s) your name|who are you|your name)", RegexOption.IGNORE_CASE)
    private val thanks = Regex("(?:thank you|thanks|thank you so much|thanks a lot|thank u|thx)", RegexOption.IGNORE_CASE)
    private val howAreYou = Regex("how are you(?: doing)?(?: today)?", RegexOption.IGNORE_CASE)
    private val hello = Regex("(?:hi|hello|hey)", RegexOption.IGNORE_CASE)
    private val goodTimeOfDay = Regex("good (morning|afternoon|evening|night)", RegexOption.IGNORE_CASE)
    private val goodbye = Regex(
        "(?:thank you|thanks|thank you so much|thanks a lot|thank u|thx|good night|bye|goodbye|bye bye|see you)(?: nova)?",
        RegexOption.IGNORE_CASE,
    )

    /** "Thanks", "bye", "good night": the conversation is over and Nova stops listening. */
    fun saysGoodbye(text: String): Boolean = goodbye.matches(text.trim().trimEnd('.', '!', '?', ',').trim())

    fun reply(text: String, random: Random, hour: Int): String? {
        val t = text.trim().trimEnd('.', '!', '?', ',').trim()
        goodTimeOfDay.matchEntire(t)?.let { match ->
            val said = match.groupValues[1].lowercase()
            return if (said == "night") "Good night! Sleep well." else "${Nova.greetBack(said, hour)} How can I help?"
        }
        return when {
            askName.matches(t) -> "I'm Nova, short for SuperNova."
            thanks.matches(t) -> listOf("You're welcome!", "Anytime!", "Happy to help!").random(random)
            howAreYou.matches(t) -> "I'm great, thanks for asking! How can I help?"
            Regex("(?:bye|goodbye|bye bye|see you)(?: nova)?", RegexOption.IGNORE_CASE).matches(t) -> "Bye! Call me anytime."
            hello.matches(t) -> "Hi! How can I help?"
            else -> null
        }
    }
}

/** Understands "yes" and "no" when Nova asks you to confirm something. */
internal object Answers {
    private val yes = Regex(
        "(?:yes|yeah|yep|yup|sure|ok|okay|correct|right|send|send it|do it|go ahead|please do|yes please)(?: please| nova)?",
    )
    private val no = Regex("(?:no|nope|nah|cancel|don't|do not|stop|never ?mind|forget it|no thanks)(?: .*)?")

    private val done = Regex("(?:no|nope|nah|no thanks|no thank you|nothing|nothing else|that's it|that is it)")

    fun isYes(text: String) = yes.matches(normalize(text))
    fun isNo(text: String) = no.matches(normalize(text))

    /** Only a plain "no" or "nothing": not a sentence that merely starts with "no". */
    fun isDone(text: String) = done.matches(normalize(text))

    private fun normalize(text: String) =
        text.lowercase().replace('’', '\'').replace(Regex("[^a-z' ]"), " ").replace(Regex("\\s+"), " ").trim()
}
