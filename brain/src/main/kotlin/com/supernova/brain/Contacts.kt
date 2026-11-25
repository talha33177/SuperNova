package com.supernova.brain

import kotlin.math.max
import kotlin.math.min

data class Contact(val name: String, val number: String, val nicknames: List<String> = emptyList())

sealed interface ContactMatch {
    data object None : ContactMatch
    data class One(val contact: Contact) : ContactMatch
    /** Two or more contacts fit equally well, so Nova asks which one. */
    data class Several(val contacts: List<Contact>) : ContactMatch
}

/**
 * Finds the contact a spoken name refers to. Handles spelling differences from speech
 * recognition ("Raheem" for "Rahim"), first or last name only, and family words
 * ("mom", "ammu", "abbu") that match a contact saved under any of those words.
 */
class ContactMatcher(private val contacts: List<Contact>) {

    /** Up to [count] names that sound a bit like [spoken], best first, for "Did you mean …?". */
    fun closest(spoken: String, count: Int = 2): List<Contact> = contacts
        .map { it to score(spoken, it) }
        .filter { it.second >= 0.7 }
        .sortedByDescending { it.second }
        .take(count)
        .map { it.first }

    fun find(spoken: String): ContactMatch {
        val scored = contacts
            .map { it to score(spoken, it) }
            .filter { it.second >= MIN_SCORE }
            .sortedByDescending { it.second }
        if (scored.isEmpty()) return ContactMatch.None
        val best = scored.first().second
        val close = scored.filter { best - it.second < CLOSE }.map { it.first }
        return if (close.size == 1) ContactMatch.One(close.first()) else ContactMatch.Several(close.take(3))
    }

    private fun score(spoken: String, contact: Contact): Double {
        val said = normalize(spoken)
        if (said.isEmpty()) return 0.0
        val saidSound = phonetic(said)
        val saidParts = saidSound.split(' ')
        var best = 0.0
        for (name in listOf(contact.name) + contact.nicknames) {
            val written = normalize(name)
            if (written.isEmpty()) continue
            if (said == written) return 1.0
            if (sameFamilyWord(said, written)) best = max(best, 0.97)
            // "mother" for a contact saved as "Ammu Gp": the family word is one part of the name.
            if (written.split(' ').any { sameFamilyWord(said, it) }) best = max(best, 0.96)
            val sound = phonetic(written)
            if (saidSound == sound) best = max(best, 0.98)
            val parts = sound.split(' ')
            val similarity = when {
                // Part of a name ("Rahim" for "Rahim Khan"): compare with each run of name parts of
                // the same length. An exact part clearly beats a similar one ("Ammu" vs "Ammur").
                saidParts.size < parts.size -> (0..parts.size - saidParts.size).maxOf { start ->
                    val piece = parts.subList(start, start + saidParts.size)
                    if (piece == saidParts) 0.95 else partsSimilarity(saidParts, piece) * 0.88
                }
                saidParts.size == parts.size -> partsSimilarity(saidParts, parts)
                else -> jaroWinkler(saidSound, sound)
            }
            best = max(best, similarity)
        }
        return best
    }

    /** Compares names part by part, so "Rahim Uddin" and "Rahim Khan" don't look alike just because of "Rahim". */
    private fun partsSimilarity(a: List<String>, b: List<String>): Double =
        a.indices.sumOf { jaroWinkler(a[it], b[it]) } / a.size

    companion object {
        private const val MIN_SCORE = 0.82
        private const val CLOSE = 0.05

        private val FAMILY_WORDS = listOf(
            setOf("mom", "mum", "mother", "mommy", "mummy", "ammu", "amma", "ammi", "maa", "ma"),
            setOf("dad", "father", "daddy", "papa", "abbu", "abba", "baba"),
            setOf("brother", "bro", "bhai", "bhaiya", "bhaia"),
            setOf("sister", "sis", "apu", "apa", "didi"),
        )

        private val SOUND_RULES = listOf(
            "ee" to "i", "ii" to "i", "oo" to "u", "uu" to "u", "ou" to "u", "aa" to "a",
            "ph" to "f", "ck" to "k", "q" to "k", "kh" to "k", "gh" to "g", "bh" to "b",
            "dh" to "d", "th" to "t", "sh" to "s",
        )

        fun normalize(text: String): String =
            text.lowercase().replace(Regex("[^\\p{L}\\p{Nd}]+"), " ").trim()

        private fun sameFamilyWord(a: String, b: String): Boolean = FAMILY_WORDS.any { a in it && b in it }

        /** Makes common spelling variants sound alike: "raheem" and "rahim", "shakil" and "sakil". */
        fun phonetic(text: String): String = text.split(' ').joinToString(" ") { word ->
            var w = word
            for ((from, to) in SOUND_RULES) w = w.replace(from, to)
            w = w.replace(Regex("(.)\\1+"), "$1")
            if (w.length > 3 && w.endsWith("h")) w = w.dropLast(1)
            w
        }

        /** Jaro-Winkler similarity: 1.0 means the same, 0.0 means nothing in common. */
        fun jaroWinkler(a: String, b: String): Double {
            if (a == b) return 1.0
            if (a.isEmpty() || b.isEmpty()) return 0.0
            val window = max(0, max(a.length, b.length) / 2 - 1)
            val aMatched = BooleanArray(a.length)
            val bMatched = BooleanArray(b.length)
            var matches = 0
            for (i in a.indices) {
                for (j in max(0, i - window)..min(b.length - 1, i + window)) {
                    if (!bMatched[j] && a[i] == b[j]) {
                        aMatched[i] = true
                        bMatched[j] = true
                        matches++
                        break
                    }
                }
            }
            if (matches == 0) return 0.0
            var transpositions = 0
            var k = 0
            for (i in a.indices) {
                if (!aMatched[i]) continue
                while (!bMatched[k]) k++
                if (a[i] != b[k]) transpositions++
                k++
            }
            val m = matches.toDouble()
            val jaro = (m / a.length + m / b.length + (m - transpositions / 2.0) / m) / 3.0
            var prefix = 0
            while (prefix < min(4, min(a.length, b.length)) && a[prefix] == b[prefix]) prefix++
            return jaro + prefix * 0.1 * (1 - jaro)
        }
    }
}
