package com.supernova.assistant.core

import android.app.Activity
import android.media.ToneGenerator
import android.os.Bundle

/**
 * Android opens this when a headset or earbuds send their "voice assistant" signal (once
 * SuperNova is chosen to handle it). During Nova mode it starts a conversation with Nova.
 */
class VoiceCommandActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val extras = intent.extras?.keySet()?.sorted()?.joinToString().orEmpty()
        EventLog.add(
            "ASSISTANT",
            "Voice-assistant signal: ${intent.action}" + if (extras.isEmpty()) "" else " (extras: $extras)",
        )
        if (NovaService.running.value) {
            NovaService.wake()
        } else {
            EventLog.add("ASSISTANT", "Start Nova mode first to talk to Nova this way")
            Beeper.beep(ToneGenerator.TONE_PROP_ACK)
        }
        finish()
    }
}
