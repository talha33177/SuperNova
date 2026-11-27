package com.supernova.brain

/**
 * What Nova remembers about you: short facts in your own words ("My name is Rafi", "My office is
 * in Gulshan", "Ammu is my mom"). The phone keeps them; they go to the AI with each question so
 * her answers are personal.
 */
interface Memory {
    fun facts(): List<String>
    fun save(facts: List<String>)
}

class InMemoryMemory(initial: List<String> = emptyList()) : Memory {
    private var list = initial
    override fun facts() = list
    override fun save(facts: List<String>) {
        list = facts
    }
}

/** Adding, forgetting and reading facts, shared by the phone and the tests. */
object Facts {
    const val MAX = 100

    /** Adds [fact]. A newer fact about the same thing ("My office is in Banani") replaces the older one. */
    fun remember(memory: Memory, fact: String): String {
        val clean = tidy(fact)
        val subject = subject(clean)
        val kept = memory.facts().filterNot { it.equals(clean, ignoreCase = true) || (subject != null && subject(it) == subject) }
        memory.save((kept + clean).takeLast(MAX))
        return clean
    }

    /** Forgets facts mentioning [about] (or the newest one if null); returns how many. */
    fun forget(memory: Memory, about: String?): Int {
        val facts = memory.facts()
        if (facts.isEmpty()) return 0
        if (about.isNullOrBlank()) {
            memory.save(facts.dropLast(1))
            return 1
        }
        val words = about.lowercase().split(Regex("\\W+")).filter { it.length > 2 && it !in setOf("that", "the", "about", "my") }
        if (words.isEmpty()) return 0
        val (gone, kept) = facts.partition { fact -> words.any { it in fact.lowercase() } }
        memory.save(kept)
        return gone.size
    }

    /**
     * Forgets the one saved fact [fact] refers to: the same words (ignoring case and the full stop), or
     * else the fact that shares most of its words. Returns the fact forgotten, or null if none fits.
     */
    fun forgetOne(memory: Memory, fact: String): String? {
        val facts = memory.facts()
        fun words(s: String) = s.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 1 }.toSet()
        val wanted = words(fact)
        if (wanted.isEmpty()) return null
        val gone = facts.firstOrNull { it.trimEnd('.').equals(fact.trim().trimEnd('.'), ignoreCase = true) }
            ?: facts.map { it to (words(it) intersect wanted).size }
                .filter { (it, shared) -> shared * 10 >= wanted.size * 7 && shared * 10 >= words(it).size * 5 }
                .maxByOrNull { it.second }?.first
            ?: return null
        memory.save(facts - gone)
        return gone
    }

    /** Your name, if you told Nova: "My name is Rafi" → "Rafi". */
    fun name(memory: Memory): String? = memory.facts().asReversed().firstNotNullOfOrNull { fact ->
        Regex("(?i)^my name is ([\\p{L}' -]{2,30}?)\\.?$").find(fact)?.groupValues?.get(1)?.trim()
    }

    /**
     * Where "home" or "the office" is, from what you told Nova ("My office is in Gulshan" →
     * "Gulshan"). Any other place name comes back as it is.
     */
    fun place(memory: Memory, name: String): String {
        val wanted = name.trim().lowercase().removePrefix("the ").removePrefix("my ").trim()
        val patterns = if (wanted == "home" || wanted == "house") {
            listOf("^(?:my home|my house|home) is (?:in|at|near|on) (.+?)\\.?$", "^i live (?:in|at|near|on) (.+?)\\.?$")
        } else {
            listOf("^my ${Regex.escape(wanted)} is (?:in|at|near|on) (.+?)\\.?$")
        }
        return memory.facts().asReversed().firstNotNullOfOrNull { fact ->
            patterns.firstNotNullOfOrNull { Regex(it, RegexOption.IGNORE_CASE).find(fact)?.groupValues?.get(1)?.trim() }
        } ?: name.trim()
    }

    /** How to say words: "Rafi is pronounced Raafee" → Rafi to Raafee. */
    fun pronunciations(memory: Memory): Map<String, String> = memory.facts().mapNotNull { fact ->
        Regex("(?i)^(.+?) is pronounced (?:as |like )?(.+?)\\.?$").find(fact)?.let { it.groupValues[1].trim() to it.groupValues[2].trim() }
    }.toMap()

    /** Replaces words with how they should be said, before Nova speaks. */
    fun forSpeech(memory: Memory, text: String): String =
        pronunciations(memory).entries.fold(text) { acc, (word, said) ->
            acc.replace(Regex("\\b${Regex.escape(word)}\\b", RegexOption.IGNORE_CASE), said)
        }

    /** First person, capital letter, full stop: "my office is in gulshan" → "My office is in gulshan." */
    private fun tidy(fact: String): String {
        val t = fact.trim().trimEnd('.', '!', ' ')
            .replace(Regex("^(?i)(?:that |remember |please )+"), "")
        return t.replaceFirstChar(Char::uppercaseChar)
    }

    /** "My office is …" and "My office is …" are about the same thing; so are "X is pronounced …". */
    private fun subject(fact: String): String? =
        Regex("(?i)^(my [\\p{L} ]{2,30}? (?:is|are)|[\\p{L}]+ is pronounced)\\b").find(fact)?.groupValues?.get(1)?.lowercase()
}
