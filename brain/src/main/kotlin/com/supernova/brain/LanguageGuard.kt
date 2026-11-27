package com.supernova.brain

/**
 * Nova speaks English and Bangla only. Gemini Live sometimes hears a few unclear words as Spanish
 * or German and answers in that language; this spots such answers (from the transcript of what
 * she's saying) so the phone can stop her and ask again in English.
 */
object LanguageGuard {
    /**
     * Scripts that are never English or Bangla: Devanagari (Hindi), Arabic, Cyrillic, Chinese, Japanese, Korean, Thai.
     * Bangla's full stop "।" (and "॥") live in the Devanagari block, so they're left out: otherwise every
     * Bangla sentence counted as Hindi and Nova was cut off mid-message.
     */
    private val otherScripts = Regex("[\\u0900-\\u0963\\u0966-\\u097F\\u0600-\\u06FF\\u0400-\\u04FF\\u4E00-\\u9FFF\\u3040-\\u30FF\\uAC00-\\uD7AF\\u0E00-\\u0E7F]")

    /** Letters English never needs (Spanish, Portuguese, French, German …). */
    private val foreignLetters = Regex("[¿¡ñãõçßäöüéèêëáàâíìîóòôúùû]", RegexOption.IGNORE_CASE)

    /** Everyday words of other languages that aren't English words. */
    private val foreignWords = setOf(
        "el", "los", "las", "una", "unos", "que", "qué", "es", "está", "eres", "soy", "por", "para", "pero", "con",
        "hola", "gracias", "bueno", "muy", "sí", "puedo", "puedes", "ayudar", "ayudarte", "perdona", "lugar",
        "und", "ich", "nicht", "der", "die", "das", "ist", "ja", "nein", "danke", "bitte", "manche", "wirklich",
        "le", "les", "est", "oui", "merci", "bonjour", "avec", "pour", "vous", "je",
        "você", "obrigado", "olá", "também",
    )

    /** False when [text] is clearly neither English nor Bangla. Empty or very short text counts as allowed. */
    fun allowed(text: String): Boolean {
        val t = text.trim()
        if (t.length < 3) return true
        if (otherScripts.containsMatchIn(t)) return false
        if (foreignLetters.containsMatchIn(t)) return false
        val words = t.lowercase().split(Regex("[^\\p{L}]+")).filter { it.isNotEmpty() }
        val foreign = words.count { it in foreignWords }
        return foreign < 2 && !(words.size <= 3 && foreign >= 1 && words.size == foreign)
    }
}
