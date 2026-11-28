package com.supernova.brain

import java.time.LocalDateTime
import java.time.format.TextStyle
import java.util.Locale

/**
 * Someone who called you. [name] is how your contacts know them (null for a number that isn't saved),
 * [number] the number they called from (null for an app call from someone Nova only knows by name).
 * Both null: a private number.
 */
data class Caller(val name: String?, val number: String?) {
    /** How Nova says who it was: "Ammu", "a number ending in 4 5 6 7", or "a private number". */
    val spoken: String
        get() = name ?: number?.let { CallWords.numberEnding(it) } ?: "a private number"
}

/** A call you didn't take. [app] is null for a phone call, else the app it came through ("WhatsApp"). */
data class MissedCall(val caller: Caller, val at: LocalDateTime, val app: String? = null)

/** What Nova says about calls. */
object CallWords {
    /** "a number ending in 4 5 6 7": the last digits are enough to recognise it, and quick to say. */
    fun numberEnding(number: String): String {
        val digits = number.filter { it.isDigit() }
        return if (digits.length < 4) "an unknown number" else "a number ending in " + digits.takeLast(4).toList().joinToString(" ")
    }

    /** While it rings: "Ammu is calling.", "WhatsApp call from Ammu." */
    fun incoming(caller: Caller, app: String? = null): String = when {
        app != null -> "$app call from ${caller.spoken}."
        caller.name != null -> "${caller.name} is calling."
        else -> "Call from ${caller.spoken}."
    }

    /**
     * While it rings, when you can answer by voice. The question has both "yes" and "no" in it, so if the
     * mic ever caught her own voice it could only read as unclear (see CallReplies), never as an answer.
     */
    fun incomingAsk(caller: Caller, app: String? = null): String = incoming(caller, app) + " Should I answer, yes or no?"

    /** After a call you didn't take: "You missed a call from Ammu. Call back, or send your busy message?" */
    fun missed(call: MissedCall): String {
        val what = call.app?.let { "a $it call" } ?: "a call"
        val private = call.caller.name == null && call.caller.number == null
        return "You missed $what from ${call.caller.spoken}." + if (private) "" else " Call back, or send your busy message?"
    }

    /**
     * "Who called?": "You missed 3 calls. Ammu called at 5:12 PM, and Karim called twice, last at 5:40 PM."
     * [calls] newest first.
     */
    fun summary(calls: List<MissedCall>, now: LocalDateTime): String {
        if (calls.isEmpty()) return "No missed calls."
        val byCaller = calls.groupBy { it.caller.spoken } // in order of each caller's newest call
        val parts = byCaller.values.take(4).map { theirs ->
            val last = theirs.first()
            val via = last.app?.let { " on $it" } ?: ""
            when (theirs.size) {
                1 -> "${last.caller.spoken} called$via ${at(last.at, now)}"
                2 -> "${last.caller.spoken} called$via twice, last ${at(last.at, now)}"
                else -> "${last.caller.spoken} called$via ${theirs.size} times, last ${at(last.at, now)}"
            }
        }
        val others = byCaller.size - parts.size
        val all = if (others > 0) parts + "$others more" else parts
        val list = if (all.size == 1) all.single() else all.dropLast(1).joinToString(", ") + ", and " + all.last()
        val intro = if (calls.size == 1) "" else "You missed ${calls.size} calls. "
        return intro + list.replaceFirstChar(Char::uppercaseChar) + "."
    }

    /** "at 5:12 PM", "yesterday at 9 PM", "on Monday at 9 PM". */
    private fun at(time: LocalDateTime, now: LocalDateTime): String {
        val clock = TimeWords.clock(time.hour, time.minute)
        return when (time.toLocalDate()) {
            now.toLocalDate() -> "at $clock"
            now.toLocalDate().minusDays(1) -> "yesterday at $clock"
            else -> "on ${time.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)} at $clock"
        }
    }
}

/** What you said to "Ammu is calling. Should I answer, yes or no?" */
enum class CallReply {
    ANSWER,
    DECLINE,

    /** Decline, and send them your busy message ("no, tell them I'm riding"). */
    DECLINE_BUSY,
}

/** Reads your answer to a ringing call. Anything unclear is null, and then the call simply rings on. */
object CallReplies {
    private val strongYes = Regex("\\b(?:answer(?: it)?|pick (?:it )?up|accept|take (?:it|the call)|receive|connect(?: it)?|put (?:them|him|her|it) through|dhoro|dharo)\\b")
    private val weakYes = Regex("\\b(?:yes|yeah|yep|yup|ok|okay|sure|go ahead|alright|haan|han|ha|hae|ji)\\b")
    private val strongNo = Regex("\\b(?:reject|decline|cut(?: it| the call)?|hang up|ignore(?: it)?|end (?:it|the call)|kete dao|kato|kete)\\b")
    // Not "don't" alone: "I don't know who that is" isn't a no (notAnswer catches "don't answer").
    private val weakNo = Regex("\\b(?:no|nope|nah|na|not now|later|leave it)\\b")
    private val notAnswer = Regex("\\b(?:don't|dont|do not|never|no need to)\\b(?: \\w+){0,2} (?:answer|pick|take|accept|receive)\\b")
    private val busy = Regex("\\b(?:busy|riding|driving|on the bike|text (?:them|him|her)|message|tell (?:them|him|her))\\b")

    /** The first of the recognizer's guesses that's a clear answer. */
    fun fromGuesses(guesses: List<String>): CallReply? = guesses.firstNotNullOfOrNull { parse(it) }

    fun parse(said: String): CallReply? {
        val t = said.lowercase().replace('’', '\'').replace(Regex("[^a-z' ]"), " ").replace(Regex("\\s+"), " ").trim()
        if (t.isEmpty()) return null
        if (notAnswer.containsMatchIn(t)) return if (busy.containsMatchIn(t)) CallReply.DECLINE_BUSY else CallReply.DECLINE
        val yes = strongYes.containsMatchIn(t) || weakYes.containsMatchIn(t)
        val no = strongNo.containsMatchIn(t) || weakNo.containsMatchIn(t)
        val isBusy = busy.containsMatchIn(t)
        return when {
            yes && (no || isBusy) -> null // "yes or no", "no, answer it": unclear, so do nothing
            yes -> CallReply.ANSWER
            no || isBusy -> if (isBusy) CallReply.DECLINE_BUSY else CallReply.DECLINE
            else -> null
        }
    }
}
