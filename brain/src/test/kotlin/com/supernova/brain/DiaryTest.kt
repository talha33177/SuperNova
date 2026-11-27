package com.supernova.brain

import com.supernova.brain.ai.Tools
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Nova's diary of earlier days, and looking back with it. */
class DiaryTest {
    private val today = LocalDate.of(2026, 11, 28)
    private val thursday = LocalDate.of(2026, 11, 26)
    private val friday = LocalDate.of(2026, 11, 27)

    private fun said(date: LocalDate, h: Int, m: Int, text: String, nova: Boolean = false) = PastLine(date.atTime(h, m), nova, text)

    private val lines = listOf(
        said(thursday, 18, 27, "I'm meeting Karim after office at Banani"),
        said(thursday, 18, 27, "Nice, have fun!", nova = true),
        said(friday, 9, 5, "Remind me to buy fuel at 6"),
        said(friday, 21, 40, "Tomorrow is my weekend so I can relax"),
        said(today, 8, 0, "How's the weather?"),
    )

    @Test
    fun aDayReadsLikeAConversation() {
        assertEquals(
            "[18:27] User: I'm meeting Karim after office at Banani\n[18:27] Nova: Nice, have fun!",
            Diary.dayText(lines.filter { it.at.toLocalDate() == thursday }),
        )
    }

    @Test
    fun theAIsEntryIsTidied() {
        assertEquals("", Diary.entryFrom("NOTHING")) // nothing worth keeping: the day is done
        assertEquals("", Diary.entryFrom("Nothing."))
        assertNull(Diary.entryFrom(null)) // no answer (no internet): try again later
        assertNull(Diary.entryFrom("   "))
        assertEquals("Talha met Karim after work in Banani.", Diary.entryFrom("\"Talha met Karim after work in Banani.\""))
        assertTrue(Diary.entryFrom("A long day. ".repeat(100))!!.length <= 501)
    }

    @Test
    fun onlyFinishedDaysWithoutAnEntryAreWritten() {
        assertEquals(listOf(thursday, friday), Diary.daysToWrite(lines, emptyList(), today)) // not today
        assertEquals(listOf(friday), Diary.daysToWrite(lines, listOf(DiaryEntry(thursday, "")), today)) // "" counts as done
        val old = said(today.minusDays(30), 10, 0, "Long ago")
        assertEquals(listOf(thursday, friday), Diary.daysToWrite(lines + old, emptyList(), today)) // only the last two weeks
    }

    @Test
    fun theDiaryForTheAI() {
        val entries = listOf(
            DiaryEntry(friday, "Talha set a fuel reminder for 6 PM and looked forward to his weekend."),
            DiaryEntry(thursday, "Talha met Karim after work in Banani."),
            DiaryEntry(LocalDate.of(2026, 11, 25), ""),
        )
        assertEquals(
            listOf(
                "- Thu 26 Nov: Talha met Karim after work in Banani.",
                "- Fri 27 Nov: Talha set a fuel reminder for 6 PM and looked forward to his weekend.",
            ),
            Diary.forPrompt(entries, today),
        )
        val prompt = Nova.systemPrompt(today.atTime(9, 0), diary = Diary.forPrompt(entries, today))
        assertTrue("Your diary of earlier days" in prompt && "- Thu 26 Nov: Talha met Karim" in prompt, prompt)
    }

    @Test
    fun recallADay() {
        val entries = listOf(DiaryEntry(thursday, "Talha met Karim after work in Banani."))
        assertEquals(
            "From the diary, on Thursday 26 November: Talha met Karim after work in Banani.",
            Recall.search(entries, lines, query = null, date = thursday, today = today),
        )
        // No diary entry yet (written once the day is over): what was said that day.
        assertEquals(
            "Yesterday the user said: \"Remind me to buy fuel at 6\"; \"Tomorrow is my weekend so I can relax\".",
            Recall.search(entries, lines, query = null, date = friday, today = today),
        )
        assertEquals(
            "There's nothing in the diary or the conversations for Monday 23 November.",
            Recall.search(entries, lines, null, LocalDate.of(2026, 11, 23), today),
        )
    }

    @Test
    fun recallATopic() {
        val entries = listOf(DiaryEntry(thursday, "Talha met Karim after work in Banani."))
        val found = Recall.search(entries, lines, query = "Karim", date = null, today = today)
        assertTrue(found.startsWith("Thu 26 Nov (diary): Talha met Karim"), found)
        assertTrue("the user said: \"I'm meeting Karim after office at Banani\"" in found, found)
        assertEquals(
            "There's nothing about Cox's Bazar in the diary or the earlier conversations.",
            Recall.search(entries, lines, "Cox's Bazar", null, today),
        )
        assertTrue(Recall.search(entries, lines, "what did I say", null, today).startsWith("Ask about a topic"))
    }

    @Test
    fun theRecallTool() {
        val args = buildJsonObject { put("query", JsonPrimitive("Karim")) }
        assertEquals(Command.Recall("Karim", null), Tools.toCommand("recall", args))
        assertNull(Tools.toCommand("recall", buildJsonObject { }))
    }
}
