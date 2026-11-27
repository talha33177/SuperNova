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

    /**
     * Nova's "I'm listening" sound: two soft, rising bell-like notes (E5 then B5, about a quarter of a
     * second), played the moment she wakes, so you can start talking straight away. Through the headset's
     * call audio when it's open ([callAudio]), since that's where her voice goes. Returns how long it plays (ms).
     */
    fun chime(callAudio: Boolean): Long {
        val rate = 16_000
        val samples = ShortArray(rate * 260 / 1000)
        fun note(startMs: Int, freq: Double, lengthMs: Int, decayS: Double) {
            val start = rate * startMs / 1000
            for (i in 0 until rate * lengthMs / 1000) {
                val t = i / rate.toDouble()
                val attack = minOf(1.0, t / 0.006) // no click at the start
                val envelope = attack * kotlin.math.exp(-t / decayS)
                val tone = kotlin.math.sin(2 * Math.PI * freq * t) + 0.25 * kotlin.math.sin(4 * Math.PI * freq * t)
                val at = start + i
                if (at < samples.size) samples[at] = (samples[at] + 0.28 * 32767 * envelope * tone / 1.25).toInt().coerceIn(-32767, 32767).toShort()
            }
        }
        note(0, 659.25, 120, 0.05)
        note(95, 987.77, 165, 0.07)
        return runCatching {
            val track = android.media.AudioTrack.Builder()
                .setAudioAttributes(
                    android.media.AudioAttributes.Builder()
                        .setUsage(if (callAudio) android.media.AudioAttributes.USAGE_VOICE_COMMUNICATION else android.media.AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                )
                .setAudioFormat(
                    android.media.AudioFormat.Builder().setSampleRate(rate)
                        .setChannelMask(android.media.AudioFormat.CHANNEL_OUT_MONO)
                        .setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT).build(),
                )
                .setTransferMode(android.media.AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(samples.size * 2)
                .build()
            track.write(samples, 0, samples.size)
            track.play()
            handler.postDelayed({ runCatching { track.release() } }, 700L)
            samples.size * 1000L / rate
        }.getOrElse {
            EventLog.add("SOUND", "Couldn't play the chime: ${it.message}")
            0L
        }
    }
}
