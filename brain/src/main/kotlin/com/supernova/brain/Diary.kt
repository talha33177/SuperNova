package com.supernova.brain

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One day of Nova's diary: a few sentences about what mattered in that day's conversations ("" = nothing did). */
data class DiaryEntry(val date: LocalDate, val text: String)

/** A line of an earlier conversation (not notes, not other people's messages read aloud). */
data class PastLine(val at: LocalDateTime, val fromNova: Boolean, val text: String)

/**
 * Nova's diary. Once a day is over, the AI writes down in a few sentences what mattered in it, so she
 * remembers earlier days the way a friend would ("you were meeting Karim after work on Thursday")
 * without the AI reading every old conversation on every request, which would make her slower.
 */
object Diary {
    /** Instructions for the AI that writes one day's entry. */
    val WRITER_PROMPT = """
        You keep a private diary for Nova, the user's voice assistant, so she remembers earlier days like a friend.
        Below is one day of conversation between the user and Nova. Write 1 to 4 short sentences, in the third
        person ("Talha ..." or "The user ..."), about what mattered: what the user did, planned, asked for or
        decided, how they felt, and people, places and times they mentioned. Leave out greetings, small talk,
        Nova's own answers unless they matter, and facts about the world. Keep names and times exact.
        Write in English. If nothing in the day is worth remembering, reply with exactly: NOTHING
    """.trimIndent()

    private const val MAX_DAY_CHARS = 6_000
    private const val MAX_ENTRY_CHARS = 500

    /** The day's conversation as the AI reads it: "[18:27] User: …", oldest first; the end is kept if it's long. */
    fun dayText(lines: List<PastLine>): String {
        val clock = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)
        val all = lines.sortedBy { it.at }.map { "[${it.at.format(clock)}] ${if (it.fromNova) "Nova" else "User"}: ${it.text.replace(Regex("\\s+"), " ").trim()}" }
        val kept = ArrayDeque<String>()
        var chars = 0
        for (line in all.asReversed()) {
            if (chars + line.length > MAX_DAY_CHARS) break
            kept.addFirst(line)
            chars += line.length + 1
        }
        return kept.joinToString("\n")
    }

    /**
     * The AI's entry, tidied up. Null when there's no usable reply (no internet, an error): the day is tried
     * again later. "" when the AI found nothing worth keeping: the day is done.
     */
    fun entryFrom(reply: String?): String? {
        val text = reply?.trim()?.trim('"', '\'', '*', '-', ' ')?.replace(Regex("\\s+"), " ")?.trim() ?: return null
        if (text.isEmpty()) return null
        if (Regex("(?i)^nothing\\.?$").matches(text)) return ""
        return if (text.length <= MAX_ENTRY_CHARS) text else text.take(MAX_ENTRY_CHARS).substringBeforeLast(". ", text.take(MAX_ENTRY_CHARS)) + "."
    }

    /** Finished days in the last [lookBack] days with conversation but no entry yet, oldest first (at most [max]). */
    fun daysToWrite(lines: List<PastLine>, entries: List<DiaryEntry>, today: LocalDate, max: Int = 3, lookBack: Long = 14): List<LocalDate> {
        val done = entries.map { it.date }.toSet()
        return lines.asSequence().map { it.at.toLocalDate() }
            .filter { it.isBefore(today) && !it.isBefore(today.minusDays(lookBack)) && it !in done }
            .distinct().sorted().take(max).toList()
    }

    /** The diary for the AI's instructions: "- Thu 26 Nov: …", oldest first, the last [days] days before [today]. */
    fun forPrompt(entries: List<DiaryEntry>, today: LocalDate, days: Long = 14): List<String> =
        entries.filter { it.text.isNotBlank() && it.date.isBefore(today) && !it.date.isBefore(today.minusDays(days)) }
            .sortedBy { it.date }
            .map { "- ${day(it.date)}: ${it.text}" }

    /** The days the diary covers, so their raw conversation needn't go to the AI as well. */
    fun coveredDays(entries: List<DiaryEntry>): Set<LocalDate> = entries.map { it.date }.toSet()

    internal fun day(date: LocalDate): String = date.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH))
}

/** Looking back at earlier days: what the diary and old conversations say about a topic, or about one day. */
object Recall {
    private val ignore = setOf(
        "the", "and", "for", "with", "what", "when", "where", "who", "did", "does", "about", "that", "this", "you",
        "your", "have", "has", "had", "was", "were", "are", "tell", "said", "say", "talk", "talked", "remember", "told",
        "last", "time", "ago", "day", "days", "week", "from", "into", "our", "any", "anything", "something",
    )

    /**
     * The answer, in words Nova can say or Gemini can use. [date] is one day ("on Tuesday"), [query] a topic
     * ("Karim", "Cox's Bazar"). Diary entries come first, then a few things the user said in their own words.
     */
    fun search(entries: List<DiaryEntry>, lines: List<PastLine>, query: String?, date: LocalDate?, today: LocalDate): String {
        if (date != null) {
            val entry = entries.firstOrNull { it.date == date && it.text.isNotBlank() }
            val said = lines.filter { !it.fromNova && it.at.toLocalDate() == date }.takeLast(4).map { "\"${it.text.trim()}\"" }
            val named = when (date) {
                today -> "today"
                today.minusDays(1) -> "yesterday"
                else -> date.format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH))
            }
            val on = if (date == today || date == today.minusDays(1)) named else "on $named"
            return when {
                entry != null -> "From the diary, $on: ${entry.text}"
                said.isNotEmpty() -> "${on.replaceFirstChar(Char::uppercaseChar)} the user said: ${said.joinToString("; ")}."
                else -> "There's nothing in the diary or the conversations for $named."
            }
        }
        val words = words(query.orEmpty())
        if (words.isEmpty()) return "Ask about a topic or a day, for example Karim, or last Tuesday."
        fun score(text: String) = words(text).count { it in words }
        val diaryHits = entries.filter { it.text.isNotBlank() }.map { it to score(it.text) }.filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<DiaryEntry, Int>> { it.second }.thenByDescending { it.first.date }).take(3)
        val lineHits = lines.filter { !it.fromNova }.map { it to score(it.text) }.filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<PastLine, Int>> { it.second }.thenByDescending { it.first.at }).take(3)
        if (diaryHits.isEmpty() && lineHits.isEmpty()) return "There's nothing about ${query?.trim()} in the diary or the earlier conversations."
        val parts = diaryHits.map { (e, _) -> "${Diary.day(e.date)} (diary): ${e.text}" } +
            lineHits.map { (l, _) -> "${Diary.day(l.at.toLocalDate())}, the user said: \"${l.text.trim()}\"" }
        return parts.joinToString(" ")
    }

    private fun words(text: String): Set<String> =
        text.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 3 && it !in ignore }.toSet()
}
