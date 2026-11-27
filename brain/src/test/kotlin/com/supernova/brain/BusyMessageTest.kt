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
    fun understandsTheMisheardBusinessAndALeadingYes() {
        // Real recognizer results from 26 Nov 2026.
        listOf("yes send my business", "yes send my busy message", "just send my busy message")
            .forEach { assertEquals(Command.SendBusyReply(), LocalParser.parse(it), it) }
    }

    private fun nova() = Assistant(
        contacts = { emptyList() },
        busyText = { BusyMessage.text(null, "Talha", it) },
        replyTarget = { "Marium Shifa" },
    )

    @Test
    fun readsTheBusyMessageOutAndSendsOnlyAfterYes() = runTest {
        val nova = nova()
        nova.offerToReply() // just after reading a message: "Want to reply?"
        val asked = nova.handle("send the busy message")
        assertTrue(asked.actions.isEmpty(), "nothing is sent before you say yes")
        assertTrue(asked.expectsAnswer)
        assertTrue(asked.speech.startsWith("I'll send Marium Shifa your busy message: \"Hello! I'm SuperNova, Talha's AI assistant."), asked.speech)
        assertTrue(asked.speech.endsWith("Shall I send it?"), asked.speech)
        val sent = nova.handle("yes send it")
        assertEquals(listOf<Command>(Command.SendBusyReply()), sent.actions)
        assertEquals("", sent.speech, "the phone says how it went")
    }

    @Test
    fun noOrAChangeDoesNotSend() = runTest {
        val nova = nova()
        nova.offerToReply()
        nova.handle("send the busy message")
        assertTrue(nova.handle("no").actions.isEmpty())
    }

    @Test
    fun aReplyIsReadOutWithWhoItGoesTo() = runTest {
        val nova = nova()
        nova.offerToReply()
        assertEquals("What should I say?", nova.handle("yes").speech)
        val asked = nova.handle("I'm stuck in a jam")
        assertEquals("I'll reply to Marium Shifa: \"I'm stuck in a jam\". Shall I send it?", asked.speech)
        assertTrue(asked.actions.isEmpty())
        assertEquals(listOf<Command>(Command.Reply("I'm stuck in a jam")), nova.handle("yes").actions)
    }

    @Test
    fun yesToReadingItReadsItInsteadOfSending() = runTest {
        // 26 Nov 2026: "Shall I read it?" … "yes send the message" sent the busy message without reading.
        val nova = nova()
        nova.offerToRead()
        assertEquals(listOf<Command>(Command.ReadMessages), nova.handle("yes send the message").actions)
    }
}
