package com.supernova.assistant.core

import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper

/** Short beeps, so you can tell with the phone in your pocket when a test starts. */
object Beeper {
    private val handler = Handler(Looper.getMainLooper())

    /** [stream] is STREAM_VOICE_CALL when the headset's call audio is open, so the beep goes there too. */
    fun beep(tone: Int = ToneGenerator.TONE_PROP_BEEP, durationMs: Int = 200, stream: Int = AudioManager.STREAM_MUSIC) {
        val generator = try {
            ToneGenerator(stream, 80)
        } catch (e: RuntimeException) {
            EventLog.add("SOUND", "Couldn't play a beep: ${e.message}")
            return
        }
        generator.startTone(tone, durationMs)
        handler.postDelayed({ generator.release() }, durationMs + 400L)
    }
}
