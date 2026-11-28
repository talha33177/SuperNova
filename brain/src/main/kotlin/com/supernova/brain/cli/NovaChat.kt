package com.supernova.brain.cli

import com.supernova.brain.Assistant
import com.supernova.brain.Command
import com.supernova.brain.Contact
import com.supernova.brain.MediaAction
import com.supernova.brain.TimeWords
import com.supernova.brain.ai.LlmBrain
import com.supernova.brain.ai.Presets
import com.supernova.brain.ai.Provider
import com.supernova.brain.ai.ProviderPool
import kotlinx.coroutines.runBlocking
import java.io.File
import java.util.Properties

/**
 * Chat with Nova in the terminal, without the phone: run nova-chat.cmd in the project folder.
 * Phone actions are printed instead of carried out. AI keys are read from nova-keys.properties.
 */
fun main() {
    val providers = loadProviders(File("nova-keys.properties"))
    val brain = if (providers.isEmpty()) null else LlmBrain(ProviderPool(providers))
    val nova = Assistant(contacts = { SAMPLE_CONTACTS }, ai = brain)

    println("SuperNova text chat. Type what you'd say to Nova, for example: Hey Nova, call Rahim")
    println("Type 'quit' to stop.")
    println(
        if (providers.isEmpty()) {
            "AI: off, so only built-in commands work. Add a free key to nova-keys.properties to turn it on."
        } else {
            "AI: " + providers.joinToString(", then ")
        },
    )
    println("Sample contacts: " + SAMPLE_CONTACTS.joinToString { it.name })
    println()

    while (true) {
        print("You:  ")
        System.out.flush()
        val line = readlnOrNull() ?: break
        if (line.trim().lowercase() in setOf("quit", "exit", "bye")) break
        if (line.isBlank()) continue
        val reply = runBlocking { nova.handle(line) }
        println("Nova: " + reply.speech.ifEmpty { "(says nothing; the phone does it)" })
        reply.actions.forEach { println("      [phone would: ${describe(it)}]") }
        brain?.takeProblems()?.takeIf { it.isNotEmpty() }?.let { println("      [AI problems: ${it.joinToString("; ")}]") }
    }
}

private val SAMPLE_CONTACTS = listOf(
    Contact("Mom", "555-0101"),
    Contact("Dad", "555-0102"),
    Contact("Rahim Uddin", "555-0103"),
    Contact("Rahim Khan", "555-0104"),
    Contact("Karim", "555-0105"),
    Contact("Office", "555-0106"),
)

private fun loadProviders(file: File): List<Provider> {
    val props = Properties()
    if (file.exists()) file.reader().use { props.load(it) }
    fun value(key: String, env: String): String? =
        props.getProperty(key)?.trim()?.takeIf { it.isNotEmpty() } ?: System.getenv(env)?.trim()?.takeIf { it.isNotEmpty() }
    return buildList {
        value("groq.key", "GROQ_API_KEY")?.let { add(Presets.groq(it, value("groq.model", "GROQ_MODEL"))) }
        value("gemini.key", "GEMINI_API_KEY")?.let { add(Presets.gemini(it, value("gemini.model", "GEMINI_MODEL"))) }
        value("openrouter.key", "OPENROUTER_API_KEY")?.let { add(Presets.openRouter(it, value("openrouter.model", "OPENROUTER_MODEL"))) }
    }
}

private fun describe(command: Command): String = when (command) {
    is Command.Call -> "call ${command.contact} (${command.number})" + (command.sim?.let { " on SIM $it" } ?: "")
    is Command.Media -> when (command.action) {
        MediaAction.PLAY -> "play the music"
        MediaAction.PAUSE -> "pause the music"
        MediaAction.NEXT -> "skip to the next song"
        MediaAction.PREVIOUS -> "go back to the previous song"
        MediaAction.RESTART -> "play the song again from the start"
        MediaAction.WHAT_IS_PLAYING -> "say which song is playing"
    }
    is Command.PlayMusic -> "play \"${command.query}\"" + (command.app?.let { " on $it" } ?: "")
    is Command.Volume -> if (command.up) "turn the volume up" else "turn the volume down"
    Command.TellTime -> "say the time"
    Command.TellDate -> "say the date"
    Command.TellBattery -> "say the battery level"
    Command.ReadMessages -> "read new messages aloud"
    is Command.Reply -> "reply \"${command.text}\" to the last message"
    is Command.SendBusyReply -> "send the busy message" + (command.note?.let { " with \"$it\"" } ?: "")
    is Command.SendText -> "text ${command.contact} (${command.number}): \"${command.text}\""
    is Command.SetReminder -> "set a reminder ${TimeWords.describe(command.time)}: ${command.text}"
    is Command.SetTimer -> "set a timer for ${command.minutes} minutes"
    Command.ListReminders -> "say your reminders"
    Command.CancelReminders -> "cancel all reminders and timers"
    is Command.ShareLocation -> "send your location to ${command.contact} (${command.number})"
    is Command.Weather -> "say the weather" + (command.place?.let { " in $it" } ?: "") + (command.day?.let { " for $it" } ?: "")
    is Command.WebSearch -> "search the web for \"${command.query}\""
    is Command.Navigate -> "start Google Maps directions to ${command.place}"
    Command.StopNavigation -> "stop Google Maps directions"
    is Command.Traffic -> "compare routes to ${command.place} with live traffic"
    is Command.SaveNote -> "save the note \"${command.text}\""
    Command.ReadNotes -> "read your notes"
    Command.DeleteNotes -> "delete your notes"
    is Command.CancelReminder -> "cancel the reminder about ${command.about}"
    is Command.AddEmergencyContact -> "make ${command.contact} (${command.number}) an emergency contact"
    Command.Sos -> "send your location to your emergency contacts and call the first one"
    Command.CallBack -> "call back whoever called last"
    Command.WhoCalled -> "say who called"
    is Command.Recall -> "look back at " + listOfNotNull(command.query, command.date).joinToString(" on ")
    is Command.CheckCalendar -> "check your calendar " + (command.day?.let { "for $it" } ?: "for what's next")
    Command.Cancel -> "nothing"
    is Command.Remember -> "remember: ${command.fact}"
    is Command.Forget -> "forget " + (command.about ?: "the last thing you told her")
    is Command.ForgetFact -> "forget: ${command.fact}"
    Command.WhatDoYouKnow -> "say what she knows about you"
    Command.WhatIsMyName -> "say your name"
    is Command.Pronounce -> "say ${command.word ?: "your name"} as ${command.said}"
}
