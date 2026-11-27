package com.supernova.brain

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Nova sends something to another person only after a clear yes. "Real" phrases are Live transcripts from 25–26 Nov 2026. */
class SendConfirmationTest {
    @Test
    fun clearYesAnswers() {
        listOf(
            "Yes.", "Okay.", "Okay, that's fine.", "Okay, that's fine. That's totally fine.", // real
            "yes send it", "Okay, send", "Yeah go ahead", "Send it.", "Yes, send the message.", "sure, thanks Nova",
            "haan pathao", "haan bhai", "হ্যাঁ", "ঠিক আছে, পাঠাও",
        ).forEach { assertTrue(HeardYes.isClearYes(it), it) }
    }

    @Test
    fun aSentenceThatOnlyStartsLikeAYesIsNotOne() {
        listOf(
            "Okay, so I'm a software engineer.", "Yes, I want to let you know about", "Okay, so can you", // real
            "Okay, so what did it say", "Okay, I get it.",
            "Send my live location to one of my friend.", "yes send my busy message", // the request itself, written down late
            "Shall I send it?", "How can I help", // Nova's own voice, written down as yours
            "Yes?", "you sure?", "No.", "wait", "yes but change it to I'm stuck in traffic", "no don't send that",
            "na thak", "", "Uh", "please",
        ).forEach { assertFalse(HeardYes.isClearYes(it), it) }
    }

    private fun you(at: Long, text: String) = LiveHeard.You(at, text)
    private fun done(at: Long) = LiveHeard.NovaDone(at)

    @Test
    fun yourRequestWrittenDownLateIsNotTheYes() {
        // Drafted at 1 s. Google writes the request down afterwards, before Nova has read anything out,
        // and Gemini calls the send action again straight away: nothing may go out.
        val timeline = listOf(you(1_200, " Send my location"), you(1_300, " to Ammu."))
        assertFalse(SendConfirmation.saidYes(timeline, draftedAt = 1_000))
        assertNull(SendConfirmation.lastAnswer(timeline, draftedAt = 1_000))
    }

    @Test
    fun aYesAfterSheReadItOutSends() {
        val timeline = listOf(you(1_200, "Send my location to Ammu."), done(6_000), you(7_000, " Yes"), you(7_100, ", send it."))
        assertTrue(SendConfirmation.saidYes(timeline, draftedAt = 1_000))
        assertEquals("Yes, send it.", SendConfirmation.lastAnswer(timeline, draftedAt = 1_000))
    }

    @Test
    fun aYesFromBeforeTheMessageDoesNotCount() {
        val timeline = listOf(you(500, "Yes."), done(800), done(6_000))
        assertFalse(SendConfirmation.saidYes(timeline, draftedAt = 1_000))
    }

    @Test
    fun herOwnVoiceWrittenDownAsYoursIsNotAYes() {
        val timeline = listOf(done(6_000), you(6_200, " Shall I send it?"))
        assertFalse(SendConfirmation.saidYes(timeline, draftedAt = 1_000))
    }

    @Test
    fun yourLastAnswerCounts() {
        // "What did it say?", she reads it again, "Okay, that's fine.", then she says "Sending it now".
        val timeline = listOf(done(6_000), you(7_000, "What did it say?"), done(12_000), you(13_000, "Okay, that's fine."), done(14_000))
        assertTrue(SendConfirmation.saidYes(timeline, draftedAt = 1_000))
        // And the other way round: a yes, then second thoughts.
        val changed = listOf(done(6_000), you(7_000, "Yes."), done(8_000), you(9_000, "No, wait"))
        assertFalse(SendConfirmation.saidYes(changed, draftedAt = 1_000))
    }

    @Test
    fun normalModeSendsOnlyOnAClearYes() = runTest {
        fun nova() = Assistant(
            contacts = { emptyList() },
            busyText = { BusyMessage.text(null, "Talha", it) },
            replyTarget = { "Marium Shifa" },
        )
        val first = nova()
        first.offerToReply()
        first.handle("send the busy message")
        // How the user often starts talking: not a yes, so nothing is sent.
        assertFalse(Command.SendBusyReply() in first.handle("Okay, so what did it say").actions)

        val second = nova()
        second.offerToReply()
        second.handle("send the busy message")
        assertEquals(listOf<Command>(Command.SendBusyReply()), second.handle("Okay, that's fine.").actions)
    }
}
