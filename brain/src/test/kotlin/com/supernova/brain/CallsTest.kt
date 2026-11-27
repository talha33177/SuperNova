package com.supernova.brain

import kotlinx.coroutines.test.runTest
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Who's calling, missed calls, calling back and the busy text to a caller. */
class CallsTest {
    private val now = LocalDateTime.of(2026, 11, 27, 18, 0)
    private val ammu = Caller("Ammu Gp", "01711000111")
    private val unknown = Caller(null, "+8801999124567")
    private val contacts = listOf(Contact("Ammu Gp", "01711000111"), Contact("Karim", "01822000222"))

    private fun nova(missed: MissedCall?, sims: Sims = Sims(listOf("GP"))) = Assistant(
        contacts = { contacts },
        clock = { now },
        sims = { sims },
        missedCall = { missed },
        busyCaller = { missed?.caller },
        busyCallText = { BusyMessage.forCall(null, "Talha", it) },
    )

    @Test
    fun understandsCallBackAndWhoCalled() {
        listOf("call him back", "call back", "Call her back now.", "return the call", "call the last caller", "ring them back")
            .forEach { assertEquals(Command.CallBack, LocalParser.parse(it), it) }
        assertEquals(Command.Call("Karim"), LocalParser.parse("call Karim back"))
        assertEquals(Command.Call("mom", sim = 2), LocalParser.parse("call mom back on sim 2"))
        listOf("who called", "who called me today", "any missed calls?", "do I have any missed calls", "did anyone call me", "missed calls")
            .forEach { assertEquals(Command.WhoCalled, LocalParser.parse(it), it) }
        assertEquals(Command.Call("mom"), LocalParser.parse("call mom")) // ordinary calls are unchanged
    }

    @Test
    fun saysWhoIsCalling() {
        assertEquals("Ammu Gp is calling.", CallWords.incoming(ammu))
        assertEquals("WhatsApp call from Ammu Gp.", CallWords.incoming(ammu, "WhatsApp"))
        assertEquals("Call from a number ending in 4 5 6 7.", CallWords.incoming(unknown))
        assertEquals("Call from a private number.", CallWords.incoming(Caller(null, null)))
    }

    @Test
    fun offersToCallBackOrSendTheBusyMessage() {
        assertEquals("You missed a call from Ammu Gp. Call back, or send your busy message?", CallWords.missed(MissedCall(ammu, now)))
        assertEquals(
            "You missed a WhatsApp call from Ammu Gp. Call back, or send your busy message?",
            CallWords.missed(MissedCall(ammu, now, "WhatsApp")),
        )
        assertEquals("You missed a call from a private number.", CallWords.missed(MissedCall(Caller(null, null), now)))
    }

    @Test
    fun whoCalledSummary() {
        val calls = listOf(
            MissedCall(Caller("Karim", "01822000222"), now.withHour(17).withMinute(40)),
            MissedCall(ammu, now.withHour(17).withMinute(12)),
            MissedCall(Caller("Karim", "01822000222"), now.withHour(16).withMinute(5)),
            MissedCall(unknown, now.minusDays(1).withHour(21).withMinute(0), "WhatsApp"),
        )
        assertEquals(
            "You missed 4 calls. Karim called twice, last at 5:40 PM, Ammu Gp called at 5:12 PM, and " +
                "a number ending in 4 5 6 7 called on WhatsApp yesterday at 9 PM.",
            CallWords.summary(calls, now),
        )
        assertEquals("Ammu Gp called at 5:12 PM.", CallWords.summary(listOf(calls[1]), now))
        assertEquals("No missed calls.", CallWords.summary(emptyList(), now))
    }

    @Test
    fun yesCallsBackTheNumberTheyCalledFrom() = runTest {
        val nova = nova(MissedCall(ammu, now))
        nova.offerCallBack(MissedCall(ammu, now))
        val reply = nova.handle("yes")
        assertEquals(listOf<Command>(Command.Call("Ammu Gp", number = "01711000111")), reply.actions)
        assertTrue(reply.endsConversation)
    }

    @Test
    fun callHerBackAndAskingForTheSim() = runTest {
        val nova = nova(MissedCall(unknown, now), sims = Sims(listOf("GP", "Robi")))
        nova.offerCallBack(MissedCall(unknown, now))
        val asked = nova.handle("call her")
        assertEquals("Calling a number ending in 4 5 6 7. Which SIM: SIM 1, GP or SIM 2, Robi?", asked.speech)
        assertEquals(
            listOf<Command>(Command.Call("a number ending in 4 5 6 7", sim = 2, number = "+8801999124567")),
            nova.handle("SIM 2").actions,
        )
    }

    @Test
    fun callBackLaterInTheConversation() = runTest {
        assertEquals(listOf<Command>(Command.Call("Ammu Gp", number = "01711000111")), nova(MissedCall(ammu, now)).handle("call her back").actions)
        assertEquals("I don't know who called last.", nova(null).handle("call him back").speech)
    }

    @Test
    fun anAppCallIsCalledBackThroughContacts() = runTest {
        // A WhatsApp call shows a name but no number: the number comes from your contacts.
        val nova = nova(MissedCall(Caller("Karim", null), now, "WhatsApp"))
        assertEquals(listOf<Command>(Command.Call("Karim", number = "01822000222")), nova.handle("call back").actions)
    }

    @Test
    fun theBusyTextGoesToTheCallerOnlyAfterAClearYes() = runTest {
        val nova = nova(MissedCall(ammu, now))
        nova.offerCallBack(MissedCall(ammu, now))
        val asked = nova.handle("send the busy message")
        assertEquals(
            "I'll text Ammu Gp: \"Hello! I'm SuperNova, Talha's AI assistant. Talha is riding right now and can't take calls, " +
                "but will call you back as soon as possible.\" Shall I send it?",
            asked.speech,
        )
        assertTrue(asked.actions.isEmpty())
        assertTrue(nova.handle("Okay, so who was it?").actions.isEmpty()) // not a clear yes: nothing is sent
        nova.handle("tell her I'm riding")
        val sent = nova.handle("Yes, send it.")
        val text = sent.actions.single() as Command.SendText
        assertEquals("01711000111", text.number)
        assertTrue(text.text.contains("can't take calls"))
    }

    @Test
    fun noEndsIt() = runTest {
        val nova = nova(MissedCall(ammu, now))
        nova.offerCallBack(MissedCall(ammu, now))
        val reply = nova.handle("no")
        assertTrue(reply.actions.isEmpty())
        assertTrue(reply.endsConversation)
    }

    @Test
    fun busyMessageForCallsKeepsYourOwnWords() {
        assertTrue(BusyMessage.forCall(null, "Talha", null).contains("can't take calls, but will call you back"))
        assertEquals("Busy, call later.", BusyMessage.forCall("Busy, call later.", "Talha", null))
        assertFalse(BusyMessage.forCall(BusyMessage.DEFAULT_TEMPLATE, null, null).contains("{name}"))
    }
}
