package com.supernova.brain

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Notes, cancelling one reminder, emergency contacts and SOS. */
class HelpersTest {
    private fun nova() = Assistant(contacts = { listOf(Contact("Ammu", "111"), Contact("Abbu", "222")) })

    @Test
    fun understandsNotesAndReminders() {
        assertEquals(Command.ReadNotes, LocalParser.parse("read my notes"))
        assertEquals(Command.ReadNotes, LocalParser.parse("what did I note down"))
        assertEquals(Command.DeleteNotes, LocalParser.parse("delete all my notes"))
        assertEquals(Command.CancelReminder("fuel"), LocalParser.parse("cancel the fuel reminder"))
        assertEquals(Command.CancelReminder("buying milk"), LocalParser.parse("cancel the reminder about buying milk"))
        assertEquals(Command.CancelReminders, LocalParser.parse("cancel my reminders"))
    }

    @Test
    fun addsAnEmergencyContactWithTheirNumber() = runTest {
        assertEquals(
            listOf<Command>(Command.AddEmergencyContact("Ammu", "111")),
            nova().handle("add Ammu as my emergency contact").actions,
        )
    }

    @Test
    fun emergencyAsksFirst() = runTest {
        val nova = nova()
        val question = nova.handle("I've had an accident")
        assertTrue(question.expectsAnswer && question.actions.isEmpty(), question.speech)
        assertEquals(listOf<Command>(Command.Sos), nova.handle("yes").actions)
    }

    @Test
    fun silenceDuringAnEmergencyMeansYes() = runTest {
        val nova = nova()
        nova.handle("emergency")
        assertEquals(Command.Sos, nova.silenceMeansYes())
        assertNull(nova.silenceMeansYes(), "only once")
    }

    @Test
    fun noCancelsTheEmergency() = runTest {
        val nova = nova()
        nova.handle("help me")
        val reply = nova.handle("no")
        assertTrue(reply.actions.isEmpty() && reply.endsConversation, reply.speech)
        assertNull(nova.silenceMeansYes())
    }

    @Test
    fun silenceOtherwiseMeansNothing() = runTest {
        val nova = nova()
        nova.handle("reply see you soon")
        assertNull(nova.silenceMeansYes())
    }
}
