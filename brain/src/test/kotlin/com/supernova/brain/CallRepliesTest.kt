package com.supernova.brain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Answering or declining a ringing call by voice (asked for on 28 Nov 2026). */
class CallRepliesTest {
    private fun check(said: String, expected: CallReply?) = assertEquals(expected, CallReplies.parse(said), "\"$said\"")

    @Test
    fun answers() {
        listOf("yes", "Yes please.", "answer it", "pick up", "pick it up", "ok", "okay go ahead", "take the call", "receive it", "haan", "accept")
            .forEach { check(it, CallReply.ANSWER) }
    }

    @Test
    fun declines() {
        listOf("no", "No.", "reject", "decline it", "cut the call", "not now", "don't answer", "do not pick up", "ignore it", "na", "hang up")
            .forEach { check(it, CallReply.DECLINE) }
    }

    @Test
    fun declinesWithTheBusyMessage() {
        listOf("no, tell them I'm riding", "I'm busy", "reject and send the busy message", "don't answer, I'm driving", "text them I'm on the bike")
            .forEach { check(it, CallReply.DECLINE_BUSY) }
    }

    @Test
    fun anythingUnclearLetsItRing() {
        // Her own question, if the mic ever caught it, must never answer or decline the call.
        check(CallWords.incomingAsk(Caller("Ammu", "01711000111")), null)
        check(CallWords.incomingAsk(Caller("Ammu", null), "WhatsApp"), null)
        check("yes or no", null)
        check("no, answer it", null)
        check("who is it", null)
        check("I don't know who that is", null)
        check("", null)
        assertEquals(CallReply.ANSWER, CallReplies.fromGuesses(listOf("who is it", "yes")))
        assertNull(CallReplies.fromGuesses(emptyList()))
    }

    @Test
    fun theQuestion() {
        assertEquals("Ammu is calling. Should I answer, yes or no?", CallWords.incomingAsk(Caller("Ammu", "01711000111")))
        assertEquals("WhatsApp call from Ammu. Should I answer, yes or no?", CallWords.incomingAsk(Caller("Ammu", null), "WhatsApp"))
    }
}
