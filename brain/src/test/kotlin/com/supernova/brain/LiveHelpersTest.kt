package com.supernova.brain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What Gemini Live relies on: knowing when you're done, and doing what you already confirmed. */
class LiveHelpersTest {
    private val nova = Assistant(contacts = { listOf(Contact("Karim", "555")) })

    @Test
    fun knowsAGoodbye() {
        listOf("bye", "Okay, thanks, bye!", "that's all", "no thanks", "good night Nova", "talk to you later").forEach {
            assertTrue(nova.isGoodbye(it), it)
        }
    }

    @Test
    fun ordinarySentencesAreNotGoodbyes() {
        listOf(
            "Okay, that's fine. That's totally fine.", "tell me a joke", "So can you give me any news?",
            "I'm doing good", "can you do me a favor",
        ).forEach { assertFalse(nova.isGoodbye(it), it) }
    }

    @Test
    fun aConfirmedTextIsSentWithoutAskingAgain() {
        val reply = nova.runConfirmed(Command.SendText("karim", "running late"))
        assertEquals(listOf<Command>(Command.SendText("Karim", "running late", "555")), reply.actions)
    }

    @Test
    fun aConfirmedLocationShareIsSent() {
        assertEquals(listOf<Command>(Command.ShareLocation("Karim", "555")), nova.runConfirmed(Command.ShareLocation("Karim")).actions)
    }
}
