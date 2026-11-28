package com.supernova.assistant.core

import android.os.SystemClock
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * During the "Hey Nova" test: everything the wake detector hears, as one recording
 * (files/wake-test-HHmmss.wav), with the moment of each catch in the log, so every missed try can be found
 * and replayed on the PC. The misses saved in daily use only cover loud speech: on 28 Nov the user's quiet
 * "Hey Nova"s on the phone's mic never reached them, and the saved clips held other people's talk instead.
 */
object WakeTestRecorder {
    private const val SAMPLE_RATE = 16_000
    private const val MAX_SECONDS = 80

    private var buffer: ShortArray? = null
    private var length = 0
    private var startedAt = 0L

    @Synchronized
    fun start() {
        buffer = ShortArray(SAMPLE_RATE * MAX_SECONDS)
        length = 0
        startedAt = SystemClock.elapsedRealtime()
    }

    /** Seconds since the test started, to log each catch at its place in the recording. */
    @Synchronized
    fun elapsed(): Double = (SystemClock.elapsedRealtime() - startedAt) / 1000.0

    /** The mic's audio, raw like the saved misses ([read] samples ending now; tools/kws applies the headset gain). */
    @Synchronized
    fun feed(chunk: ShortArray, read: Int) {
        val buf = buffer ?: return
        // Keep the recording on the clock: a gap (the listener restarting after a catch) stays silent.
        val due = ((SystemClock.elapsedRealtime() - startedAt) * SAMPLE_RATE / 1000).toInt() - read
        if (due > length) length = minOf(due, buf.size)
        val n = minOf(read, buf.size - length)
        if (n > 0) {
            System.arraycopy(chunk, 0, buf, length, n)
            length += n
        }
    }

    /** Saves the recording into [dir] (keeping the last 3) and returns its file name, or null if none was running. */
    fun stop(dir: File): String? {
        val samples: ShortArray
        synchronized(this) {
            val buf = buffer ?: return null
            samples = buf.copyOf(length)
            buffer = null
        }
        if (samples.isEmpty()) return null
        val name = "wake-test-" + SimpleDateFormat("HHmmss", Locale.US).format(Date()) + ".wav"
        return runCatching {
            val data = ByteBuffer.allocate(44 + samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
            data.put("RIFF".toByteArray()).putInt(36 + samples.size * 2).put("WAVEfmt ".toByteArray())
            data.putInt(16).putShort(1).putShort(1).putInt(SAMPLE_RATE).putInt(SAMPLE_RATE * 2).putShort(2).putShort(16)
            data.put("data".toByteArray()).putInt(samples.size * 2)
            samples.forEach { data.putShort(it) }
            File(dir, name).writeBytes(data.array())
            dir.listFiles { f -> f.name.startsWith("wake-test-") }.orEmpty()
                .sortedByDescending { it.lastModified() }.drop(3).forEach { it.delete() }
            name
        }.getOrNull()
    }
}
