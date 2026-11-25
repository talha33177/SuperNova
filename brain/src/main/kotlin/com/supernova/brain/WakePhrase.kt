package com.supernova.brain

/** Finds and removes "Hey Nova", "Good morning Nova" and similar from what was said. */
object WakePhrase {
    /** [greeting] is "morning", "afternoon", "evening" or "night" when the user greeted Nova. */
    data class Result(val greeting: String?, val rest: String)

    // Through a helmet, Google often hears "Hey Nova" as "Lenovo", "Innova" or "Renuka", so those count too.
    private val leading = Regex(
        """^\s*(?:(?:hey|hi|hello|ok|okay|yo)[\s,]+|good\s+(morning|afternoon|evening|night)[\s,]+)?""" +
            """(?:super\s*nova|nova|lenovo|innova|inova|renuka|enova|minnova)\b[\s,.!?]*""",
        RegexOption.IGNORE_CASE,
    )
    private val trailing = Regex("""[\s,]+(?:super\s*nova|nova)[\s.!?]*$""", RegexOption.IGNORE_CASE)

    /** Returns null when Nova's name isn't at the start or the end of the sentence. */
    fun strip(sentence: String): Result? {
        leading.find(sentence)?.let { match ->
            val greeting = match.groupValues[1].lowercase().ifEmpty { null }
            return Result(greeting, sentence.substring(match.range.last + 1).trim())
        }
        trailing.find(sentence)?.let { match ->
            return Result(null, sentence.substring(0, match.range.first).trim())
        }
        return null
    }
}
