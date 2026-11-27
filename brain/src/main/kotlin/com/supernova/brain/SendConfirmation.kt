package com.supernova.brain

/** What Gemini Live wrote down of your words, and when Nova finished speaking, in the order it happened. */
sealed interface LiveHeard {
    /** When it happened (SystemClock.elapsedRealtime() on the phone). */
    val at: Long

    /** A piece of what you said, as Google wrote it down. */
    data class You(override val at: Long, val text: String) : LiveHeard

    /** Nova finished a turn and her voice has finished playing. */
    data class NovaDone(override val at: Long) : LiveHeard
}

/**
 * Whether to send a text, reply, busy message or location that Nova read out in Gemini Live.
 *
 * Google writes your words down a moment late, in no fixed order with its tool calls, and Nova's own
 * voice is sometimes written down as yours (25 Nov 2026: "How can I help" was logged as the user). So
 * your request itself ("send my location to Ammu") or her question ("Shall I send it?") must never
 * count as the yes. Only your last answer after she finished reading the message out counts, and it
 * has to be a clear yes ([HeardYes.isClearYes]).
 */
object SendConfirmation {
    /**
     * What you last answered after Nova finished reading out the message drafted at [draftedAt]: your
     * words between her turns, the most recent that aren't empty. Null if she hasn't finished reading it
     * out yet, or you haven't answered.
     */
    fun lastAnswer(timeline: List<LiveHeard>, draftedAt: Long): String? {
        var readOut = false
        var current = StringBuilder()
        var last: String? = null
        for (event in timeline) {
            if (event.at < draftedAt) continue
            when (event) {
                is LiveHeard.NovaDone -> {
                    if (readOut && current.isNotBlank()) last = current.toString()
                    readOut = true
                    current = StringBuilder()
                }
                is LiveHeard.You -> if (readOut) current.append(event.text)
            }
        }
        if (current.isNotBlank()) last = current.toString()
        return last?.trim()
    }

    /** True if your last answer since Nova read out the message drafted at [draftedAt] is a clear yes. */
    fun saidYes(timeline: List<LiveHeard>, draftedAt: Long): Boolean =
        lastAnswer(timeline, draftedAt)?.let { HeardYes.isClearYes(it) } == true
}
