package com.supernova.brain

import com.supernova.brain.ai.ChatMessage
import com.supernova.brain.ai.LlmBrain
import com.supernova.brain.ai.NoAiAvailable
import java.time.Duration
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.random.Random

/**
 * What Nova says, what the phone should do, and how the conversation goes on: she's waiting for
 * your answer ([expectsAnswer]), or she's finished and stops listening ([endsConversation]).
 * Otherwise she keeps listening for a moment, in case you have another request.
 */
data class NovaReply(
    val speech: String,
    val actions: List<Command> = emptyList(),
    val expectsAnswer: Boolean = false,
    val endsConversation: Boolean = false,
)

/**
 * The phone's SIM cards for calls: [names] in slot order (SIM 1 first), and the SIM the phone uses
 * without asking ([default]), or null when the phone asks every time.
 */
data class Sims(val names: List<String> = emptyList(), val default: Int? = null) {
    val needsChoice: Boolean get() = names.size > 1 && default == null
}

/** Remembers which SIM you use for each contact, so Nova only asks the first time. */
interface SimMemory {
    fun simFor(contact: String): Int?
    fun remember(contact: String, sim: Int)
}

/** A [SimMemory] that forgets when the app closes (the phone app keeps it on the phone instead). */
class InMemorySimMemory : SimMemory {
    private val sims = mutableMapOf<String, Int>()
    override fun simFor(contact: String): Int? = sims[contact.trim().lowercase()]
    override fun remember(contact: String, sim: Int) {
        sims[contact.trim().lowercase()] = sim
    }
}

/**
 * Nova's brain: turns what you said into a spoken reply and phone actions.
 * Everyday commands are handled on the phone; everything else goes to the AI, if a key is set.
 */
class Assistant(
    private val contacts: () -> List<Contact>,
    private val ai: LlmBrain? = null,
    private val clock: () -> LocalDateTime = LocalDateTime::now,
    private val random: Random = Random.Default,
    private val sims: () -> Sims = { Sims() },
    private val simMemory: SimMemory = InMemorySimMemory(),
    /** What Nova knows about you. */
    val memory: Memory = InMemoryMemory(),
    /** Your busy message with a note added, exactly as it will be sent (the phone knows your words from Settings). */
    private val busyText: (note: String?) -> String = { BusyMessage.text(null, null, it) },
    /** Who the message Nova last read is from ("Marium Shifa"), so she can say who a reply goes to. */
    private val replyTarget: () -> String? = { null },
    /** The end of your earlier conversations with Nova, for the AI ("[Wed 26 Nov 18:27] User: …"). */
    private val earlierConversation: () -> List<String> = { emptyList() },
    /** The call you missed last, while it's recent enough to call back ("call them back"). */
    private val missedCall: () -> MissedCall? = { null },
    /**
     * Who your busy message goes to when the last thing Nova told you about was a missed call: that
     * caller, by SMS. Null when it was a message (then the busy message replies to that message).
     */
    private val busyCaller: () -> Caller? = { null },
    /** Your busy message for someone whose call you missed, with a note added. */
    private val busyCallText: (note: String?) -> String = { BusyMessage.forCall(null, null, it) },
    /**
     * The SIM you'd use for [number], from your call history: the one you last used with them, or the one
     * you use for nearly all calls. Null when there's no clear answer (then Nova asks).
     */
    private val usualSim: (number: String?) -> Int? = { null },
    /** Nova's diary of earlier days for the AI ("- Thu 26 Nov: …"), see Diary. */
    private val diary: () -> List<String> = { emptyList() },
    /** True while you're on the go with a headset (her answers are one short sentence then); false at the phone. */
    private val onTheGo: () -> Boolean = { true },
) {
    private sealed interface Pending {
        data class ChooseContact(val command: Command, val options: List<Contact>) : Pending
        data class ChooseSim(val call: Command.Call) : Pending
        data class Confirm(val command: Command) : Pending

        /** Nova read a message and asked "Want to reply?" */
        data object OfferReply : Pending

        /** You said you want to reply: whatever you say next is the reply. */
        data object ReplyText : Pending

        /** Nova asked "What's your name?" */
        data object AskName : Pending

        /** "You missed a call from Ammu. Call back, or send your busy message?" */
        data class OfferCallBack(val call: MissedCall) : Pending
    }

    private var pending: Pending? = null

    /** A new message was announced ("Shall I read it?"): "yes" reads it. */
    fun offerToRead() {
        lastTurn = clock() // a fresh offer, so the 5-minute memory doesn't forget it
        pending = Pending.Confirm(Command.ReadMessages)
    }

    /**
     * You didn't answer Nova's question. For "Emergency! Shall I …?" silence means yes (you may not
     * be able to speak), so this returns the emergency to carry out; otherwise null.
     */
    fun silenceMeansYes(): Command? {
        val waiting = pending
        if (waiting is Pending.Confirm && waiting.command == Command.Sos) {
            pending = null
            return Command.Sos
        }
        return null
    }

    /** After a traffic report: "Shall I start directions?" A "yes" starts them. */
    fun offerToNavigate(place: String) {
        lastTurn = clock()
        pending = Pending.Confirm(Command.Navigate(place))
    }

    /** Nova read a message and asked "Want to reply?": "yes" asks what to say, "no" ends. */
    fun offerToReply() {
        lastTurn = clock()
        pending = Pending.OfferReply
    }

    /** Nova said you missed [call] and asked "Call back, or send your busy message?" */
    fun offerCallBack(call: MissedCall) {
        lastTurn = clock()
        pending = Pending.OfferCallBack(call)
    }

    /**
     * You declined a call with "no, I'm riding": the busy text for [caller], read out with "Shall I send it?",
     * and sent only after a clear yes, the same as after a missed call.
     */
    fun busyTextFor(caller: Caller): NovaReply {
        lastTurn = clock()
        return busyTextTo(caller, null)
    }

    private val history = ArrayDeque<ChatMessage>()
    private var lastTurn: LocalDateTime? = null

    /** What you said (or typed, [typed]: then the AI answers in writing, at more length) and Nova's reply. */
    suspend fun handle(utterance: String, typed: Boolean = false): NovaReply {
        val now = clock()
        lastTurn?.let { if (Duration.between(it, now).toMinutes() >= MEMORY_MINUTES) forget() }
        lastTurn = now

        val wake = WakePhrase.strip(utterance)
        val text = (wake?.rest ?: utterance).trim()
        if (text.isEmpty()) {
            return if (wake != null) {
                NovaReply(Nova.greeting(wake.greeting, now.hour, random, Facts.name(memory)), expectsAnswer = true)
            } else {
                NovaReply("")
            }
        }
        val reply = respond(text, now, typed)
        remember(text, reply)
        val greeting = wake?.greeting
        return if (greeting != null && reply.speech.isNotEmpty()) {
            reply.copy(speech = "${Nova.greetBack(greeting, now.hour)} ${reply.speech}")
        } else {
            reply
        }
    }

    /**
     * Speech recognizers return several guesses for what was said. Use the first one Nova
     * understands by herself (including an answer to her question), otherwise the most likely one.
     */
    fun bestGuess(alternatives: List<String>): String {
        require(alternatives.isNotEmpty()) { "no guesses" }
        return alternatives.firstOrNull { understands(it) } ?: alternatives.first()
    }

    /** True when [utterance] is already a complete request Nova knows (so she can stop listening early). */
    fun understandsNow(utterance: String): Boolean = pending != Pending.ReplyText && pending != Pending.AskName && understands(utterance)

    private fun understands(utterance: String): Boolean {
        val text = (WakePhrase.strip(utterance)?.rest ?: utterance).trim()
        if (text.isEmpty()) return true
        val waitingFor = pending
        val answersQuestion = when (waitingFor) {
            is Pending.ChooseContact -> Answers.isNo(text) || pick(text, waitingFor.options) != null
            is Pending.ChooseSim -> Answers.isNo(text) || pickSim(text, sims()) != null
            is Pending.Confirm -> Answers.isYes(text) || Answers.isNo(text)
            Pending.OfferReply -> Answers.isYes(text) || Answers.isNo(text)
            is Pending.OfferCallBack -> Answers.isYes(text) || Answers.isNo(text)
            Pending.ReplyText, Pending.AskName -> true
            null -> false
        }
        return answersQuestion || LocalParser.parse(text) != null || SmallTalk.reply(text, random, clock().hour) != null
    }

    /** Forgets the conversation (after 5 quiet minutes, Nova starts fresh). */
    fun forget() {
        history.clear()
        pending = null
    }

    private suspend fun respond(text: String, now: LocalDateTime, typed: Boolean = false): NovaReply {
        val situation = when {
            typed -> Situation.TYPED
            onTheGo() -> Situation.ON_THE_GO
            else -> Situation.AT_THE_PHONE
        }
        pending?.let { waiting ->
            pending = null
            answerPending(waiting, text, now)?.let { return it }
        }
        SmallTalk.reply(text, random, now.hour)?.let {
            return NovaReply(it, endsConversation = SmallTalk.saysGoodbye(text))
        }
        // "I'm Talha" (Google writes names with a capital letter, which tells them apart from "I'm tired").
        introducedName(text)?.let { return perform(Command.Remember("My name is $it"), now) }
        LocalParser.parse(text)?.let { return perform(it, now) }
        // After the commands, so "stop the music" still pauses; a plain "no" or "nope" ends the conversation.
        if (Answers.isDone(text)) return NovaReply("OK.", endsConversation = true)
        nameOnly(text)?.let { return it }
        // Without the AI (no key, or no internet), key words still get everyday requests done.
        LooseParser.parseConfident(text)?.let { return perform(it, now) }
        val brain = ai ?: return LooseParser.parse(text)?.let { perform(it, now) } ?: NovaReply(CANT_HELP)
        return try {
            val instructions = Nova.systemPrompt(now, memory.facts(), earlierConversation(), diary(), situation)
            val answer = brain.ask(history.toList() + ChatMessage("user", text), instructions)
            // Facts the AI noticed in the conversation are saved quietly; her spoken answer stays as it is.
            // Out-of-date facts go first, so a correction ("my office ends at 6:30 now") keeps its new fact.
            val outdated = answer.commands.filterIsInstance<Command.ForgetFact>()
            outdated.forEach { Facts.forgetOne(memory, it.fact) }
            val noticed = answer.commands.filterIsInstance<Command.Remember>()
            noticed.forEach { Facts.remember(memory, it.fact) }
            val actions = answer.commands - noticed.toSet() - outdated.toSet()
            if (actions.isEmpty() && (noticed.isNotEmpty() || outdated.isNotEmpty())) {
                // The AI only changed what Nova knows and said nothing: ask again for an answer, without tools this time.
                val spoken = answer.speech?.takeIf { it.isNotBlank() }
                    ?: runCatching {
                        brain.ask(history.toList() + ChatMessage("user", text), instructions, allowTools = false).speech
                    }.getOrNull()?.takeIf { it.isNotBlank() }
                NovaReply(spoken ?: "Got it.")
            } else if (actions.isNotEmpty()) {
                performAll(actions, now)
            } else {
                NovaReply(answer.speech?.takeIf { it.isNotBlank() } ?: "Sorry, I didn't catch that.")
            }
        } catch (e: NoAiAvailable) {
            LooseParser.parse(text)?.let { perform(it, now) } ?: NovaReply(AI_UNAVAILABLE)
        }
    }

    /**
     * "I'm Talha", "I am Talha t a l h a", "Hi, this is Talha" → "Talha". Only when the word after
     * "I'm" is written with a capital letter (Google does that for names), so "I'm tired" isn't a name.
     */
    private fun introducedName(text: String): String? {
        val match = Regex(
            "^(?:(?:hi|hello|hey)[, ]+)?(?:[Ii] am|I'm|[Tt]his is|[Mm]y name's)\\s+(\\p{Lu}[\\p{L}']{1,20}(?:\\s\\p{Lu}[\\p{L}']{1,20})?)" +
                "(?:\\s+(?:\\p{L}\\s+)+\\p{L})?[.!]?$",
        ).find(text.trim()) ?: return null
        return match.groupValues[1].takeIf { it.lowercase() !in notNames }
    }

    /** Your answer to "What's your name?": "Talha", "it's Talha", "my name is Talha t a l h a". */
    private fun nameFrom(answer: String): String? {
        val words = answer.trim().trimEnd('.', '!')
            .replace(Regex("^(?i)(?:my name is|my name's|it's|it is|i am|i'm|call me|this is)\\s+"), "")
            .split(Regex("\\s+"))
            .filter { it.length > 1 } // drop spelled-out letters: "t a l h a"
        if (words.isEmpty() || words.size > 3) return null
        val name = words.take(2).joinToString(" ") { it.replaceFirstChar(Char::uppercaseChar) }
        return name.takeIf { it.lowercase() !in notNames }
    }

    private val notNames = setOf("fine", "good", "ok", "okay", "here", "back", "ready", "sorry", "no", "yes", "not", "nova")

    /** "My office is in Gulshan." → "Your office is in Gulshan." */
    private fun aboutYou(fact: String): String = fact
        .replace(Regex("^My\\b"), "Your").replace(Regex("^I'm\\b"), "You're").replace(Regex("^I am\\b"), "You are")
        .replace(Regex("^I\\b"), "You").replace(Regex("\\bmy\\b"), "your").replace(Regex("\\bme\\b"), "you")
        .let { if (it.endsWith(".")) it else "$it." }

    private fun performAll(commands: List<Command>, now: LocalDateTime): NovaReply {
        val speech = mutableListOf<String>()
        val actions = mutableListOf<Command>()
        var ends = false
        for (command in commands) {
            val reply = perform(command, now)
            if (reply.speech.isNotEmpty()) speech += reply.speech
            actions += reply.actions
            ends = ends || reply.endsConversation
            if (reply.expectsAnswer) return NovaReply(speech.joinToString(" "), actions, expectsAnswer = true)
        }
        return NovaReply(speech.joinToString(" "), actions, endsConversation = ends)
    }

    /**
     * Carries out [command] as if you had asked for it: finds the contact, works out reminder times
     * and so on. Used by Gemini Live, which decides what you want and asks the phone to do it.
     */
    fun runCommand(command: Command): NovaReply {
        lastTurn = clock()
        return perform(command, clock())
    }

    /**
     * Like [runCommand], for things the user already confirmed out loud ("Text Karim I'm late?" …
     * "yes"): Gemini Live asks first, so Nova doesn't ask a second time. Questions Nova still needs
     * answered (which contact, which SIM) come back as questions.
     */
    fun runConfirmed(command: Command): NovaReply {
        val reply = runCommand(command)
        val waiting = pending
        if (waiting is Pending.Confirm) {
            pending = null
            return NovaReply(doneSpeech(waiting.command), listOf(waiting.command))
        }
        return reply
    }

    /** True when Nova just asked you to confirm something ("Text Karim: …? Say yes to send.") and waits for the answer. */
    fun waitingForYes(): Boolean = pending is Pending.Confirm

    /** True when [text] is you saying goodbye or that you're done ("thanks, bye", "that's all"). */
    fun isGoodbye(text: String): Boolean {
        val t = text.trim().trimEnd('.', '!', '?', ',').trim()
        return SmallTalk.saysGoodbye(t) || Answers.isDone(t) ||
            Regex("(?i).*\\b(bye|goodbye|good night|that's all|that is all|nothing else|see you|talk (to you )?later|stop talking)\\b.*").matches(t)
    }

    private fun perform(command: Command, now: LocalDateTime): NovaReply = when (command) {
        is Command.Call -> withContact(command, command.contact) { c -> dial(command.copy(contact = c.name, number = c.number)) }
        Command.CallBack -> missedCall()?.let { callBack(it.caller) } ?: NovaReply("I don't know who called last.")
        Command.WhoCalled -> NovaReply("", listOf(command)) // the phone has the call log
        is Command.Recall -> NovaReply("", listOf(command)) // the phone has the diary and earlier conversations
        is Command.CheckCalendar -> NovaReply("", listOf(command)) // the phone has the calendar
        // Starting music or skipping a song hands the audio back to the music, so Nova stops listening.
        is Command.Media -> NovaReply(
            mediaSpeech(command.action),
            listOf(command),
            endsConversation = command.action in
                setOf(MediaAction.PLAY, MediaAction.NEXT, MediaAction.PREVIOUS, MediaAction.RESTART),
        )
        is Command.PlayMusic -> NovaReply(
            "Playing ${command.query}${command.app?.let { " on $it" } ?: ""}.",
            listOf(command),
            endsConversation = true,
        )
        is Command.Volume -> NovaReply(if (command.up) "Volume up." else "Volume down.", listOf(command))
        Command.TellTime -> NovaReply("It's ${TimeWords.clock(now.hour, now.minute)}.")
        Command.TellDate -> NovaReply("Today is ${now.format(DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.ENGLISH))}.")
        Command.TellBattery, Command.ReadMessages -> NovaReply("", listOf(command))
        is Command.Reply -> ask(command, replyQuestion(command.text))
        is Command.SendText -> withContact(command, command.contact) { c ->
            ask(command.copy(contact = c.name, number = c.number), "Text ${c.name}: \"${command.text}\"? Say yes to send.")
        }
        is Command.SetReminder -> {
            val time = TimeWords.resolve(command.time, now)
            NovaReply("OK, I'll remind you ${TimeWords.describe(time)}: ${command.text}.", listOf(command.copy(time = time)))
        }
        is Command.SetTimer -> NovaReply(
            "Timer set for ${TimeWords.describe(ReminderTime.InMinutes(command.minutes)).removePrefix("in ")}.",
            listOf(command),
        )
        Command.ListReminders, Command.CancelReminders -> NovaReply("", listOf(command)) // the phone knows the list
        is Command.Remember -> {
            val fact = Facts.remember(memory, command.fact)
            val name = Regex("(?i)^my name is (.+?)\\.?$").find(fact)?.groupValues?.get(1)
            NovaReply(if (name != null) "Nice to meet you, $name! I'll remember that." else "Got it, I'll remember that.")
        }
        is Command.ForgetFact -> NovaReply(
            Facts.forgetOne(memory, command.fact)?.let { "OK, I've forgotten that." } ?: "I don't remember that one.",
        )
        is Command.Forget -> NovaReply(
            when (Facts.forget(memory, command.about)) {
                0 -> if (command.about == null) "There's nothing to forget." else "I don't remember anything about that."
                1 -> "OK, I've forgotten that."
                else -> "OK, I've forgotten those."
            },
        )
        Command.WhatIsMyName -> {
            val name = Facts.name(memory)
            if (name != null) {
                NovaReply("You're $name!")
            } else {
                pending = Pending.AskName
                NovaReply("I don't know your name yet. What is it?", expectsAnswer = true)
            }
        }
        Command.WhatDoYouKnow -> {
            val facts = memory.facts()
            NovaReply(
                if (facts.isEmpty()) {
                    "Not much yet! Tell me things like: remember that my office is in Gulshan."
                } else {
                    "Here's what I know about you. " + facts.takeLast(8).joinToString(" ") { aboutYou(it) }
                },
            )
        }
        is Command.Pronounce -> {
            val word = command.word ?: Facts.name(memory)
            if (word == null) {
                NovaReply("Tell me your name first: say my name is, and then your name.")
            } else {
                Facts.remember(memory, "$word is pronounced ${command.said}")
                NovaReply("OK, I'll say it like that from now on. $word.")
            }
        }
        is Command.ShareLocation -> withContact(command, command.contact) { c ->
            ask(command.copy(contact = c.name, number = c.number), "Send your location to ${c.name}?")
        }
        is Command.Weather -> NovaReply("", listOf(command))
        is Command.WebSearch -> NovaReply("", listOf(command)) // the phone searches and says what it found
        // "home" and "the office" come from what you told Nova; the phone does the rest and says how it went.
        Command.StopNavigation -> NovaReply("", listOf(command)) // the phone stops Google Maps and says how it went
        is Command.Navigate -> NovaReply("", listOf(Command.Navigate(Facts.place(memory, command.place))), endsConversation = true)
        is Command.Traffic -> NovaReply("", listOf(Command.Traffic(Facts.place(memory, command.place))))
        is Command.SaveNote -> NovaReply("Noted.", listOf(command))
        Command.ReadNotes, Command.DeleteNotes, is Command.CancelReminder -> NovaReply("", listOf(command)) // the phone has them
        // Read out exactly what will be sent, and to whom, and send it only after a clear yes. After a
        // missed call it goes to the caller by SMS; otherwise it replies to the message Nova read.
        is Command.SendBusyReply -> busyCaller()?.let { busyTextTo(it, command.note) } ?: ask(
            command,
            "I'll send ${replyTarget()?.let { "$it " } ?: ""}your busy message: \"${busyText(command.note)}\" Shall I send it?",
        )
        is Command.AddEmergencyContact -> withContact(command, command.contact) { c ->
            NovaReply("", listOf(command.copy(contact = c.name, number = c.number)))
        }
        // In an emergency, saying nothing counts as yes: see [silenceMeansYes].
        Command.Sos -> {
            pending = Pending.Confirm(Command.Sos)
            NovaReply(
                "Emergency! Shall I send your location to your emergency contacts and call for help? " +
                    "Say yes or no. If you don't answer, I'll do it.",
                expectsAnswer = true,
            )
        }
        Command.Cancel -> NovaReply("OK.", endsConversation = true)
    }

    private fun withContact(command: Command, spoken: String, then: (Contact) -> NovaReply): NovaReply =
        when (val match = ContactMatcher(contacts()).find(contactWordFromMemory(spoken))) {
            ContactMatch.None -> {
                val guesses = ContactMatcher(contacts()).closest(spoken)
                if (guesses.isEmpty()) {
                    NovaReply("I couldn't find $spoken in your contacts.")
                } else {
                    // Offer the nearest names instead of a dead end: "Did you mean Ammu Gp?"
                    pending = Pending.ChooseContact(command, guesses)
                    NovaReply("I couldn't find $spoken. Did you mean ${orList(guesses.map { it.name })}?", expectsAnswer = true)
                }
            }
            is ContactMatch.One -> then(match.contact)
            is ContactMatch.Several -> {
                pending = Pending.ChooseContact(command, match.contacts)
                NovaReply("Which one: ${orList(match.contacts.map { it.name })}?", expectsAnswer = true)
            }
        }

    /**
     * "my boss" → "Rahim Khan" when you told Nova "my boss is Rahim Khan" (or "Rahim Khan is my boss").
     * Anything else comes back as it was said.
     */
    private fun contactWordFromMemory(spoken: String): String {
        val word = Regex.escape(spoken.trim().lowercase().removePrefix("my ").trim())
        if (word.isEmpty()) return spoken
        for (fact in memory.facts().asReversed()) {
            Regex("(?i)^my $word(?:'s name)? is (?:called )?(.+?)[.!]?$").find(fact)?.let { return it.groupValues[1].trim() }
            Regex("(?i)^(.+?) is my $word[.!]?$").find(fact)?.let { return it.groupValues[1].trim() }
        }
        return spoken
    }

    /** Just a contact's name ("Ammu GP"): most likely a call whose first word got lost, so ask. */
    private fun nameOnly(text: String): NovaReply? {
        if (text.split(' ').size > 4) return null
        val match = ContactMatcher(contacts()).find(text) as? ContactMatch.One ?: return null
        return ask(Command.Call(match.contact.name), "Do you want to call ${match.contact.name}?")
    }

    /**
     * Calls [call] once its number is known: on the SIM you said, the one Nova remembers for them, the one
     * your call history points to, or she asks which. She says which SIM, so a wrong guess is easy to notice
     * (and "call Faisal on SIM 2" fixes it for good). Asking every time was a question too many on the road.
     */
    private fun dial(call: Command.Call): NovaReply {
        val phoneSims = sims()
        call.sim?.let { simMemory.remember(call.contact, it) }
        val sim = (call.sim ?: simMemory.simFor(call.contact) ?: if (phoneSims.needsChoice) usualSim(call.number) else null)
            ?.takeIf { it <= phoneSims.names.size }
        val withSim = call.copy(sim = sim)
        if (withSim.sim == null && phoneSims.needsChoice) {
            // The phone would show its SIM picker, which you can't tap while riding, so ask instead.
            pending = Pending.ChooseSim(withSim)
            val options = orList(phoneSims.names.mapIndexed { i, name -> "SIM ${i + 1}, $name" })
            return NovaReply("Calling ${call.contact}. Which SIM: $options?", expectsAnswer = true)
        }
        val simWords = withSim.sim?.let { " on " + simName(phoneSims, it) } ?: ""
        return NovaReply("Calling ${call.contact}$simWords.", listOf(withSim), endsConversation = true)
    }

    /** "Grameenphone", or "SIM 2" when the phone doesn't name it. */
    private fun simName(phoneSims: Sims, sim: Int): String = phoneSims.names.getOrNull(sim - 1)?.takeIf { it.isNotBlank() } ?: "SIM $sim"

    /** "Call them back": the number they called from, or for an app call, their number in your contacts. */
    private fun callBack(caller: Caller): NovaReply {
        val number = caller.number
        return when {
            number != null -> dial(Command.Call(caller.name ?: caller.spoken, number = number))
            caller.name != null -> perform(Command.Call(caller.name), clock())
            else -> NovaReply("I can't call back a private number.")
        }
    }

    /** Your busy message by SMS to someone whose call you missed: read out first, sent only after a clear yes. */
    private fun busyTextTo(caller: Caller, note: String?): NovaReply {
        val text = busyCallText(note)
        val number = caller.number
        return when {
            number != null -> ask(Command.SendText(caller.name ?: caller.spoken, text, number), "I'll text ${caller.spoken}: \"$text\" Shall I send it?")
            caller.name != null -> withContact(Command.SendText(caller.name, text), caller.name) { c ->
                ask(Command.SendText(c.name, text, c.number), "I'll text ${c.name}: \"$text\" Shall I send it?")
            }
            else -> NovaReply("I can't text a private number.")
        }
    }

    /** "I'll reply to Marium Shifa: "I'm stuck in a jam". Shall I send it?" */
    private fun replyQuestion(text: String): String =
        "I'll reply${replyTarget()?.let { " to $it" } ?: ""}: \"$text\". Shall I send it?"

    private fun ask(command: Command, question: String): NovaReply {
        pending = Pending.Confirm(command)
        return NovaReply(question, expectsAnswer = true)
    }

    /** Your answer to Nova's question, or null if it wasn't an answer (then it's a new request). */
    private fun answerPending(waiting: Pending, text: String, now: LocalDateTime): NovaReply? = when (waiting) {
        is Pending.ChooseContact ->
            if (Answers.isNo(text)) {
                NovaReply("OK, cancelled.")
            } else {
                pick(text, waiting.options)?.let { perform(waiting.command.withContact(it.name), now) }
            }
        is Pending.ChooseSim ->
            if (Answers.isNo(text)) {
                NovaReply("OK, cancelled.")
            } else {
                pickSim(text, sims())?.let { sim ->
                    simMemory.remember(waiting.call.contact, sim)
                    NovaReply(
                        "Calling ${waiting.call.contact} on ${simName(sims(), sim)}. I'll remember that for next time.",
                        listOf(waiting.call.copy(sim = sim)),
                        endsConversation = true,
                    )
                }
            }
        is Pending.Confirm -> when {
            // A confirmed call still goes through the normal steps (finding the number, choosing a SIM).
            confirms(text, waiting.command) && waiting.command is Command.Call -> perform(waiting.command, now)
            confirms(text, waiting.command) -> NovaReply(
                doneSpeech(waiting.command),
                listOf(waiting.command),
                // Google Maps takes over the audio; an emergency call goes out straight away.
                endsConversation = waiting.command is Command.Navigate || waiting.command == Command.Sos,
            )
            // "Shall I read it?" … "yes read it", or "yes send the message" (on 26 Nov that sent the busy message unread).
            waiting.command == Command.ReadMessages && startsWithYes(text) ->
                NovaReply(doneSpeech(waiting.command), listOf(waiting.command))
            Answers.isNo(text) && waiting.command == Command.ReadMessages -> NovaReply("OK, later then.", endsConversation = true)
            Answers.isNo(text) && waiting.command == Command.Sos -> NovaReply("OK, I won't. Glad you're OK. Ride safe.", endsConversation = true)
            Answers.isNo(text) -> NovaReply("OK, cancelled.")
            else -> null
        }
        Pending.OfferReply -> when {
            Answers.isYes(text) || Regex("(?i)(?:yes,? )?(?:reply|answer)(?: (?:to )?(?:it|him|her|them))?").matches(text.trim()) -> {
                pending = Pending.ReplyText
                NovaReply("What should I say?", expectsAnswer = true)
            }
            Answers.isNo(text) -> NovaReply("OK.", endsConversation = true)
            else -> null // a new request, for example "reply I'm on my way"
        }
        Pending.AskName -> nameFrom(text)?.let { perform(Command.Remember("My name is $it"), now) }
        is Pending.OfferCallBack -> {
            val said = LocalParser.parse(text)
            when {
                Answers.isYes(text) || said == Command.CallBack || callThem.matches(LocalParser.clean(text)) -> callBack(waiting.call.caller)
                said is Command.SendBusyReply -> busyTextTo(waiting.call.caller, said.note)
                Answers.isNo(text) -> NovaReply("OK.", endsConversation = true)
                else -> null // a new request
            }
        }
        Pending.ReplyText ->
            if (Answers.isNo(text) || LocalParser.parse(text) == Command.Cancel) {
                NovaReply("OK, cancelled.")
            } else {
                ask(Command.Reply(text.trim()), replyQuestion(text.trim()))
            }
    }

    /**
     * "yes", and also "yes send it", "ok go ahead", "haan pathao", but never "yes but change it". Sending
     * something to another person takes a clear yes: "Okay, so what did it say?" starts like one but isn't.
     */
    private fun confirms(text: String, command: Command) =
        Answers.isYes(text) || if (sendsToSomeone(command)) HeardYes.isClearYes(text) else HeardYes.matches(text)

    private fun sendsToSomeone(command: Command) =
        command is Command.SendText || command is Command.Reply || command is Command.SendBusyReply || command is Command.ShareLocation

    /** "Call her", "yes call him back", "call them now": answering "Call back, or send your busy message?" */
    private val callThem = Regex("(?i)(?:yes,? )?(?:call|ring|phone)(?: (?:him|her|them))?(?: back)?(?: now)?")

    private fun startsWithYes(text: String) =
        Regex("^(?:yes|yeah|yep|yup|sure|ok|okay|go ahead|please)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text.trim())

    /** "One", "SIM 2", "the second one" or the SIM's name ("Robi"). */
    private fun pickSim(answer: String, phoneSims: Sims): Int? {
        val said = ContactMatcher.normalize(answer)
            .removePrefix("sim ").removePrefix("the ").removeSuffix(" sim").removeSuffix(" one").trim()
        SIM_WORDS[said]?.let { return it.takeIf { sim -> sim <= phoneSims.names.size } }
        val byName = phoneSims.names.indexOfFirst { name ->
            val n = ContactMatcher.normalize(name)
            n.isNotEmpty() && (said.contains(n) || n.contains(said))
        }
        return if (byName >= 0) byName + 1 else null
    }

    private fun pick(answer: String, options: List<Contact>): Contact? {
        val said = ContactMatcher.normalize(answer).removePrefix("the ").removeSuffix(" one").trim()
        ORDINALS[said]?.let { index -> return options.getOrNull(if (index < 0) options.lastIndex else index) }
        return (ContactMatcher(options).find(answer) as? ContactMatch.One)?.contact
    }

    private fun remember(text: String, reply: NovaReply) {
        history.addLast(ChatMessage("user", text))
        history.addLast(ChatMessage("assistant", reply.speech.ifBlank { "(done)" }))
        while (history.size > MAX_HISTORY) history.removeFirst()
    }

    private companion object {
        const val MEMORY_MINUTES = 5L
        const val MAX_HISTORY = 12
        const val CANT_HELP =
            "I can't answer that without my AI. I can still call people, control your music, tell the time and set reminders."
        const val AI_UNAVAILABLE =
            "My AI isn't available right now. I can still call people, control your music, tell the time and set reminders."
        val ORDINALS = mapOf(
            "first" to 0, "1st" to 0, "one" to 0, "number one" to 0,
            "second" to 1, "2nd" to 1, "two" to 1, "number two" to 1,
            "third" to 2, "3rd" to 2, "three" to 2, "number three" to 2,
            "last" to -1,
        )
        val SIM_WORDS = mapOf("1" to 1, "one" to 1, "first" to 1, "2" to 2, "two" to 2, "second" to 2)

        fun mediaSpeech(action: MediaAction) = when (action) {
            MediaAction.PLAY -> "Playing."
            MediaAction.PAUSE -> "Paused."
            MediaAction.NEXT -> "Next song."
            MediaAction.PREVIOUS -> "Previous song."
            MediaAction.RESTART -> "From the top."
            MediaAction.WHAT_IS_PLAYING -> ""
        }

        fun doneSpeech(command: Command) = when (command) {
            is Command.Reply, Command.ReadMessages, is Command.SendBusyReply -> "" // the phone says how it went, or reads the message
            is Command.SendText -> "" // the phone says whether it went
            is Command.ShareLocation, is Command.Navigate, Command.Sos -> "" // the phone says whether it went
            else -> "Done."
        }

        fun orList(names: List<String>): String = when (names.size) {
            0 -> ""
            1 -> names[0]
            else -> names.dropLast(1).joinToString(", ") + " or " + names.last()
        }

        fun Command.withContact(name: String): Command = when (this) {
            is Command.Call -> copy(contact = name)
            is Command.SendText -> copy(contact = name)
            is Command.ShareLocation -> copy(contact = name)
            is Command.AddEmergencyContact -> copy(contact = name)
            else -> this
        }
    }
}
