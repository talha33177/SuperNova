package com.supernova.brain.audio

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BandwidthTest {
    private fun measure(samples: ShortArray): Bandwidth {
        val b = Bandwidth()
        samples.toList().chunked(1600).forEach { b.add(it.toShortArray()) }
        return b
    }

    /** Loud white noise: energy at all frequencies up to 8 kHz, like full-quality audio. */
    private fun wideband(seconds: Int) = Random(1).let { r -> ShortArray(16_000 * seconds) { (r.nextGaussian() * 3000).toInt().toShort() } }

    /** The same noise with everything above about 3.4 kHz removed, like an 8 kHz phone call. */
    private fun narrowband(seconds: Int): ShortArray {
        val x = wideband(seconds)
        val taps = 101
        val fc = 3400.0 / 16_000
        val h = DoubleArray(taps) { i ->
            val m = i - taps / 2
            val sinc = if (m == 0) 2 * fc else kotlin.math.sin(2 * Math.PI * fc * m) / (Math.PI * m)
            sinc * (0.54 - 0.46 * kotlin.math.cos(2 * Math.PI * i / (taps - 1)))
        }
        val total = h.sum()
        return ShortArray(x.size) { i ->
            var y = 0.0
            for (k in 0 until taps) {
                val j = i - k + taps / 2
                if (j in x.indices) y += h[k] / total * x[j]
            }
            y.toInt().coerceIn(-32768, 32767).toShort()
        }
    }

    private fun Random.nextGaussian(): Double {
        val u = nextDouble().coerceAtLeast(1e-9)
        return kotlin.math.sqrt(-2 * kotlin.math.ln(u)) * kotlin.math.cos(2 * Math.PI * nextDouble())
    }

    @Test
    fun fullQualityIsNotNarrowband() {
        val b = measure(wideband(3))
        assertTrue(b.decided)
        assertFalse(b.narrowband, "share ${b.highShare}")
    }

    @Test
    fun phoneCallQualityIsNarrowband() {
        val b = measure(narrowband(3))
        assertTrue(b.decided)
        assertTrue(b.narrowband, "share ${b.highShare}")
    }

    @Test
    fun aSoftVoiceOnAGoodLinkIsStillFullQuality() {
        // 28 Nov 2026: the user's close, soft voice on a good R-01 link measured 0.14-0.18 % above 4 kHz, and the
        // old 0.2 % line called that phone-call quality. Real phone-call quality is never above 0.016 % (HOCO).
        fun voiceWithHighShare(share: Double): ShortArray {
            val low = 8000.0
            val high = low * kotlin.math.sqrt(share)
            return ShortArray(16_000 * 3) { i ->
                (low * kotlin.math.sin(2 * Math.PI * 300 * i / 16_000) + high * kotlin.math.sin(2 * Math.PI * 5_000 * i / 16_000)).toInt().toShort()
            }
        }
        val soft = measure(voiceWithHighShare(0.0014))
        assertTrue(soft.decided)
        assertFalse(soft.narrowband, "share ${soft.highShare}")
        val hoco = measure(voiceWithHighShare(0.00016))
        assertTrue(hoco.narrowband, "share ${hoco.highShare}")
    }

    @Test
    fun silenceDecidesNothing() {
        assertFalse(measure(ShortArray(16_000 * 3)).decided)
    }

    /** The real recordings from the helmet and the HOCO earbuds, when they're on this PC. */
    @Test
    fun realRecordings() {
        val dir = System.getenv("NOVA_TEST_AUDIO")?.let(::File) ?: return
        fun wav(name: String) = File(dir, name).takeIf { it.exists() }?.readBytes()?.let { bytes ->
            val buffer = ByteBuffer.wrap(bytes, 44, bytes.size - 44).order(ByteOrder.LITTLE_ENDIAN)
            ShortArray((bytes.size - 44) / 2) { buffer.short }
        }
        wav("wake-last.wav")?.let { println("R-01 helmet: ${measure(it).highShare}"); assertFalse(measure(it).narrowband) }
        wav("wake-hoco.wav")?.let { println("HOCO earbuds: ${measure(it).highShare}"); assertTrue(measure(it).narrowband) }
    }
}
