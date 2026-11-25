package com.supernova.brain

import kotlinx.coroutines.test.runTest
import java.time.LocalDateTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AssistantTest {
    private val contacts = listOf(Contact("Mom", "111"), Contact("Rahim Uddin", "333"), Contact("Rahim Khan", "444"))
    private val morning = LocalDateTime.of(2026, 11, 24, 8, 15)
    private val evening = LocalDateTime.of(2026, 11, 24, 17, 42)
    private fun nova(at: LocalDateTime = evening) = Assistant(contacts = { contacts }, clock = { at }, random = Random(1))

    @Test
    fun greetsWhenOnlyCalled() = runTest {
        val reply = nova().handle("Hey Nova")
        assertTrue(reply.expectsAnswer)
        assertTrue("Nova" in reply.speech, reply.speech)
    }

    @Test
    fun greetsBack() = runTest {
        val speech = nova(at = morning).handle("Good morning Nova").speech
        assertTrue(speech.startsWith("Good morning! ") && "Nova" in speech, speech)
    }

    @Test
    fun greetsWithTheRealTimeOfDay() = runTest {
        val speech = nova(at = evening).handle("Good morning Nova").speech
        assertTrue(speech.startsWith("Good evening! ") && "Nova" in speech, speech)
    }

    @Test
    fun greetingWithARequest() = runTest {
        assertEquals("Good evening! It's 5:42 PM.", nova().handle("Good evening Nova, what time is it").speech)
    }

    @Test
    fun callsAContactStraightAway() = runTest {
        val reply = nova().handle("Hey Nova, call mom")
        assertEquals("Calling Mom.", reply.speech)
        assertEquals(listOf<Command>(Command.Call("Mom", number = "111")), reply.actions)
    }

    @Test
    fun asksWhichContactWhenTwoMatch() = runTest {
        val nova = nova()
        val question = nova.handle("call Rahim")
        assertTrue(question.expectsAnswer)
        assertTrue("Rahim Uddin" in question.speech && "Rahim Khan" in question.speech, question.speech)
        assertEquals(listOf<Command>(Command.Call("Rahim Khan", number = "444")), nova.handle("Khan").actions)
    }

    @Test
    fun picksByOrderToo() = runTest {
        val nova = nova()
        val question = nova.handle("call Rahim")
        val second = if (question.speech.indexOf("Rahim Khan") > question.speech.indexOf("Rahim Uddin")) "444" else "333"
        assertEquals(second, (nova.handle("the second one").actions.single() as Command.Call).number)
    }

    @Test
    fun confirmsBeforeSendingAReply() = runTest {
        val nova = nova()
        val question = nova.handle("reply I'm on my way")
        assertTrue(question.expectsAnswer)
        assertTrue(question.actions.isEmpty())
        assertEquals(listOf<Command>(Command.Reply("I'm on my way")), nova.handle("yes").actions)
    }

    @Test
    fun cancelsWhenToldNo() = runTest {
        val nova = nova()
        nova.handle("reply see you soon")
        val reply = nova.handle("no")
        assertTrue(reply.actions.isEmpty())
        assertEquals("OK, cancelled.", reply.speech)
    }

    @Test
    fun tellsTheTime() = runTest {
        assertEquals("It's 5:42 PM.", nova().handle("what time is it").speech)
    }

    @Test
    fun worksOutWhichSixOClock() = runTest {
        val reply = nova().handle("remind me at 6 to stretch")
        assertEquals(listOf<Command>(Command.SetReminder(ReminderTime.At(18, 0), "stretch")), reply.actions)
        assertEquals("OK, I'll remind you at 6 PM: stretch.", reply.speech)
    }

    @Test
    fun asksWhichSimWhenThePhoneAsksEveryTime() = runTest {
        val nova = Assistant(contacts = { contacts }, clock = { evening }, sims = { Sims(listOf("GP", "Robi")) })
        val question = nova.handle("call mom")
        assertTrue(question.expectsAnswer)
        assertTrue(question.actions.isEmpty())
        assertTrue("GP" in question.speech && "Robi" in question.speech, question.speech)
        assertEquals(listOf<Command>(Command.Call("Mom", sim = 2, number = "111")), nova.handle("Robi").actions)
    }

    @Test
    fun simAnswerCanBeANumber() = runTest {
        val nova = Assistant(contacts = { contacts }, clock = { evening }, sims = { Sims(listOf("GP", "Robi")) })
        nova.handle("call mom")
        assertEquals(listOf<Command>(Command.Call("Mom", sim = 1, number = "111")), nova.handle("SIM one").actions)
    }

    @Test
    fun usesTheDefaultSimWithoutAsking() = runTest {
        val nova = Assistant(contacts = { contacts }, clock = { evening }, sims = { Sims(listOf("GP", "Robi"), default = 1) })
        assertEquals(listOf<Command>(Command.Call("Mom", number = "111")), nova.handle("call mom").actions)
    }

    @Test
    fun simSaidUpFrontIsUsed() = runTest {
        val nova = Assistant(contacts = { contacts }, clock = { evening }, sims = { Sims(listOf("GP", "Robi")) })
        assertEquals(listOf<Command>(Command.Call("Mom", sim = 1, number = "111")), nova.handle("call mom on sim 1").actions)
    }

    @Test
    fun remembersTheSimForEachContact() = runTest {
        val nova = Assistant(contacts = { contacts }, clock = { evening }, sims = { Sims(listOf("GP", "Robi")) })
        nova.handle("call mom")
        val answer = nova.handle("Robi")
        assertTrue("remember" in answer.speech, answer.speech)
        val again = nova.handle("call mom")
        assertTrue(!again.expectsAnswer, "she shouldn't ask again: ${again.speech}")
        assertEquals(listOf<Command>(Command.Call("Mom", sim = 2, number = "111")), again.actions)
    }

    @Test
    fun aSimSaidUpFrontIsRemembered() = runTest {
        val nova = Assistant(contacts = { contacts }, clock = { evening }, sims = { Sims(listOf("GP", "Robi")) })
        nova.handle("call mom on sim 1")
        assertEquals(listOf<Command>(Command.Call("Mom", sim = 1, number = "111")), nova.handle("call mom").actions)
    }

    @Test
    fun aNameAloneOffersACall() = runTest {
        val nova = nova()
        val question = nova.handle("Rahim Khan")
        assertEquals("Do you want to call Rahim Khan?", question.speech)
        assertTrue(question.expectsAnswer)
        assertEquals(listOf<Command>(Command.Call("Rahim Khan", number = "444")), nova.handle("yes").actions)
    }

    @Test
    fun bestGuessPrefersWhatNovaUnderstands() {
        assertEquals("call Rahim Khan", nova().bestGuess(listOf("Rahim Khan", "call Rahim Khan")))
        assertEquals("what's up", nova().bestGuess(listOf("what's up", "what sup")))
    }

    @Test
    fun bestGuessPrefersAnAnswerToHerQuestion() = runTest {
        val nova = Assistant(contacts = { contacts }, clock = { evening }, sims = { Sims(listOf("GP", "Robi")) })
        nova.handle("call mom")
        assertEquals("Robi", nova.bestGuess(listOf("Rowdy", "Robi")))
    }

    @Test
    fun answersAGreetingWithTheRealTimeOfDay() = runTest {
        assertEquals("Good evening! How can I help?", nova(at = evening).handle("good evening").speech)
        assertEquals("Good evening! How can I help?", nova(at = evening).handle("Good morning").speech)
        assertEquals("Good morning! How can I help?", nova(at = morning).handle("good morning").speech)
    }

    @Test
    fun keepsListeningAfterAnAnswer() = runTest {
        val reply = nova().handle("what time is it")
        assertTrue(!reply.endsConversation && !reply.expectsAnswer)
    }

    @Test
    fun stopsListeningAfterACallOrStartingMusic() = runTest {
        assertTrue(nova().handle("call mom").endsConversation)
        assertTrue(nova().handle("play music").endsConversation)
        assertTrue(nova().handle("next song").endsConversation)
        assertTrue(!nova().handle("pause the music").endsConversation)
    }

    @Test
    fun aSentenceStartingWithNoIsNotAGoodbye() = runTest {
        val reply = nova().handle("no I am saying what is the weather today")
        assertTrue(!reply.endsConversation)
        assertEquals(listOf<Command>(Command.Weather()), reply.actions)
    }

    @Test
    fun stopTheMusicStillPauses() = runTest {
        assertEquals(listOf<Command>(Command.Media(MediaAction.PAUSE)), nova().handle("stop the music").actions)
        assertEquals(listOf<Command>(Command.Media(MediaAction.PAUSE)), nova().handle("stop").actions)
    }

    @Test
    fun stopsListeningWhenToldSo() = runTest {
        assertTrue(nova().handle("thank you").endsConversation)
        assertTrue(nova().handle("no").endsConversation)
        assertTrue(nova().handle("that's all").endsConversation)
        assertTrue(nova().handle("good night").endsConversation)
        assertTrue(nova().handle("bye").endsConversation)
    }

    @Test
    fun greetingsVaryAndDontRepeat() {
        val random = kotlin.random.Random(7)
        val lines = List(12) { Nova.greeting(null, 10, random) }
        assertTrue(lines.zipWithNext().none { (a, b) -> a == b }, lines.toString())
        assertTrue(lines.toSet().size >= 5, lines.toString())
        assertTrue(lines.all { "Nova" in it }, lines.toString())
    }

    @Test
    fun readsAnAnnouncedMessageOnYes() = runTest {
        val nova = nova()
        nova.offerToRead()
        assertEquals(listOf<Command>(Command.ReadMessages), nova.handle("yes").actions)
    }

    @Test
    fun noToAnAnnouncedMessageEndsQuietly() = runTest {
        val nova = nova()
        nova.offerToRead()
        val reply = nova.handle("no")
        assertTrue(reply.actions.isEmpty() && reply.endsConversation)
    }

    @Test
    fun repliesAfterReading() = runTest {
        val nova = nova()
        nova.offerToReply()
        val question = nova.handle("yes")
        assertEquals("What should I say?", question.speech)
        val confirm = nova.handle("I am on my way")
        assertTrue("I am on my way" in confirm.speech && confirm.actions.isEmpty(), confirm.speech)
        assertEquals(listOf<Command>(Command.Reply("I am on my way")), nova.handle("yes").actions)
    }

    @Test
    fun aReplyCanBeSaidStraightAway() = runTest {
        val nova = nova()
        nova.offerToReply()
        nova.handle("reply see you at 8")
        assertEquals(listOf<Command>(Command.Reply("see you at 8")), nova.handle("yes").actions)
    }

    @Test
    fun readItReadsMessages() = runTest {
        assertEquals(listOf<Command>(Command.ReadMessages), nova().handle("read it").actions)
        assertEquals(listOf<Command>(Command.ReadMessages), nova().handle("what did he say").actions)
    }

    @Test
    fun knowsHerName() = runTest {
        assertEquals("I'm Nova, short for SuperNova.", nova().handle("what's your name").speech)
    }

    @Test
    fun explainsWhenTheAiIsOff() = runTest {
        val reply = nova().handle("what's the capital of Japan")
        assertTrue(reply.actions.isEmpty())
        assertTrue("call people" in reply.speech, reply.speech)
    }
}
