package com.supernova.brain

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** From the helmet test on 25 Nov: stopping navigation, "call my mother", nearest-name suggestions. */
class EasierTest {
    private val contacts = listOf(Contact("Ammu Gp", "111"), Contact("Ammur Hujur", "222"), Contact("Polash", "333"))
    private fun nova(memory: Memory = InMemoryMemory()) = Assistant(contacts = { contacts }, memory = memory)

    @Test
    fun stopsNavigation() {
        listOf("stop the navigation", "Stop the Google Map", "exit navigation", "close google maps", "I'm here", "end the route").forEach {
            assertEquals(Command.StopNavigation, LocalParser.parse(it), it)
        }
    }

    @Test
    fun callMyMotherFindsAmmuGp() = runTest {
        assertEquals(listOf<Command>(Command.Call("Ammu Gp", number = "111")), nova().handle("call my mother").actions)
        assertEquals(listOf<Command>(Command.Call("Ammu Gp", number = "111")), nova().runCommand(Command.Call("mother")).actions)
    }

    @Test
    fun suggestsTheNearestNameInsteadOfGivingUp() = runTest {
        val nova = nova()
        val first = nova.handle("call Pala") // heard on the helmet ride instead of "call Polash"
        if (first.actions.isNotEmpty()) {
            assertEquals(listOf<Command>(Command.Call("Polash", number = "333")), first.actions)
            return@runTest
        }
        val question = first
        assertTrue(question.expectsAnswer && "Polash" in question.speech, question.speech)
        assertEquals(listOf<Command>(Command.Call("Polash", number = "333")), nova.handle("Polash").actions)
    }

    @Test
    fun usesRelationshipsFromMemory() = runTest {
        val memory = InMemoryMemory(listOf("My boss is Polash"))
        assertEquals(listOf<Command>(Command.Call("Polash", number = "333")), nova(memory).handle("call my boss").actions)
    }
}
