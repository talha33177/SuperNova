package com.supernova.brain

import kotlinx.coroutines.test.runTest
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Fewer questions: on a dual-SIM phone Nova uses the SIM your history points to, and says which. */
class SimChoiceTest {
    private val contacts = listOf(Contact("Faisal", "01700000001"), Contact("Mom", "111"))
    private val sims = Sims(listOf("Grameenphone", "Robi"))

    private fun nova(history: (String?) -> Int?) =
        Assistant(contacts = { contacts }, clock = { LocalDateTime.of(2026, 11, 28, 9, 0) }, sims = { sims }, usualSim = history)

    @Test
    fun usesTheSimFromYourCallHistoryAndSaysWhich() = runTest {
        val reply = nova { number -> if (number == "01700000001") 2 else null }.handle("call Faisal")
        assertFalse(reply.expectsAnswer, "no question: ${reply.speech}")
        assertEquals("Calling Faisal on Robi.", reply.speech)
        assertEquals(listOf<Command>(Command.Call("Faisal", sim = 2, number = "01700000001")), reply.actions)
    }

    @Test
    fun asksOnlyWhenTheHistoryHasNoClearAnswer() = runTest {
        val reply = nova { null }.handle("call Faisal")
        assertTrue(reply.expectsAnswer)
        assertTrue(reply.speech.startsWith("Calling Faisal. Which SIM"), reply.speech)
    }

    @Test
    fun whatYouSaidOrChoseBeatsTheHistory() = runTest {
        val nova = nova { 2 }
        assertEquals(listOf<Command>(Command.Call("Faisal", sim = 1, number = "01700000001")), nova.handle("call Faisal on sim 1").actions)
        // Remembered from that call: the history doesn't override it.
        assertEquals("Calling Faisal on Grameenphone.", nova.handle("call Faisal").speech)
    }

    @Test
    fun aPhoneWithADefaultSimOrOneSimNeverAsks() = runTest {
        val oneSim = Assistant(contacts = { contacts }, sims = { Sims(listOf("Grameenphone")) }, usualSim = { 2 })
        assertEquals("Calling Mom.", oneSim.handle("call mom").speech) // the history isn't needed, and SIM 2 doesn't exist
        val withDefault = Assistant(contacts = { contacts }, sims = { Sims(listOf("GP", "Robi"), default = 1) }, usualSim = { 2 })
        assertEquals(listOf<Command>(Command.Call("Mom", number = "111")), withDefault.handle("call mom").actions)
    }
}
