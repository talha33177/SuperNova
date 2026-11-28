package com.supernova.assistant.core

import android.os.SystemClock
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * How loud the conversation is right now, yours or Nova's (0..1), so her mark can swell and glow with
 * the voice like Siri's orb does. The mics report what they hear as it comes in; Nova's own voice is
 * reported for the moment it will actually be heard, since it's queued a little ahead in the speaker.
 * Only read while her mark is on screen; writing costs next to nothing.
 */
object VoiceLevel {
    /** A mic level older than this is over (the mics report every 40–100 ms). */
    private const val FRESH_MS = 150L

    /** Nova's voice is known 20 ms at a time: look back this far, so each syllable still shows. */
    private const val PLAYED_MS = 60L
    private const val SLOTS = 128

    @Volatile
    private var heard = 0f

    @Volatile
    private var heardAt = 0L

    // Nova's voice, 20 ms pieces each with the time it plays, oldest overwritten first.
    private val playsAt = LongArray(SLOTS)
    private val played = FloatArray(SLOTS)
    private var next = 0

    /** What a mic hears right now, 0..1. */
    fun heard(level: Float) {
        heard = level
        heardAt = SystemClock.uptimeMillis()
    }

    /**
     * Nova's voice going into the speaker: [size] bytes of 16-bit [pcm] at [rate] Hz whose last sample
     * plays [endsInMs] from now. Each 20 ms piece is noted for the moment it will be heard.
     */
    fun playing(pcm: ByteArray, size: Int, endsInMs: Long, rate: Int) {
        val samples = size / 2
        val block = rate / 50
        var start = 0
        while (start < samples) {
            val end = minOf(samples, start + block)
            var sum = 0.0
            for (s in start until end) {
                val v = ((pcm[2 * s + 1].toInt() shl 8) or (pcm[2 * s].toInt() and 0xFF)).toShort().toDouble()
                sum += v * v
            }
            later(fromRms(sqrt(sum / (end - start))), endsInMs - (samples - start) * 1000L / rate)
            start = end
        }
    }

    @Synchronized
    private fun later(level: Float, inMs: Long) {
        playsAt[next] = SystemClock.uptimeMillis() + inMs
        played[next] = level
        next = (next + 1) % SLOTS
    }

    /** Her voice was cut off (you talked over her): what was queued won't be heard. */
    @Synchronized
    fun stopPlaying() = playsAt.fill(0L)

    /** The level to show now, 0..1: the mic's latest, or the loudest bit of Nova's voice heard just now. */
    @Synchronized
    fun now(): Float {
        val now = SystemClock.uptimeMillis()
        var level = if (now - heardAt < FRESH_MS) heard else 0f
        for (i in 0 until SLOTS) {
            if (playsAt[i] in (now - PLAYED_MS + 1)..now) level = maxOf(level, played[i])
        }
        return level
    }

    /** A 16-bit signal's loudness as 0..1: quiet room (-48 dBFS) is 0, a loud voice close by (-14 dBFS) is 1. */
    fun fromRms(rms: Double): Float {
        if (rms < 1.0) return 0f
        val dbfs = 20 * log10(rms / 32768.0)
        return ((dbfs + 48) / 34).toFloat().coerceIn(0f, 1f)
    }
}
