package com.supernova.brain

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BusyMessageTest {
    @Test
    fun understandsTheWaysYouAskForIt() {
        listOf(
            "send the busy message", "send them a professional reply", "reply with the riding message",
            "send an auto reply", "tell them I'm riding", "tell him I'm on my bike", "let them know I'm busy",
        ).forEach { assertEquals(Command.SendBusyReply(), LocalParser.parse(it), it) }
        assertEquals(Command.SendBusyReply("I'll call after 6"), LocalParser.parse("tell them I'm riding and I'll call after 6"))
        // An ordinary reply is still an ordinary reply.
        assertEquals(Command.Reply("I'm on my way"), LocalParser.parse("reply I'm on my way"))
        assertEquals(Command.Reply("I'll call back later"), LocalParser.parse("tell her I'll call back later"))
    }

    @Test
    fun writesTheMessageWithYourName() {
        val text = BusyMessage.text(null, "Talha")
        assertEquals(
            "Hello! I'm SuperNova, Talha's AI assistant. Talha is riding right now and can't read messages, " +
                "but will text you back as soon as possible.",
            text,
        )
    }

    @Test
    fun neverSaysNameInBracesWithoutAName() {
        val text = BusyMessage.text(null, null)
        assertFalse("{name}" in text, text)
        assertTrue(text.startsWith("Hello! I'm SuperNova, an AI assistant."), text)
    }

    @Test
    fun usesYourOwnWordsAndNote() {
        assertEquals(
            "Busy riding, {name} will reply soon.".replace("{name}", "Talha") + " Talha says: I'll call after 6.",
            BusyMessage.text("Busy riding, {name} will reply soon.", "Talha", "i'll call after 6"),
        )
    }

    @Test
    fun theBrainHandsItToThePhone() = runTest {
        val nova = Assistant(contacts = { emptyList() })
        nova.offerToReply() // just after reading a message: "Want to reply?"
        assertEquals(listOf<Command>(Command.SendBusyReply()), nova.handle("send the busy message").actions)
    }
}
