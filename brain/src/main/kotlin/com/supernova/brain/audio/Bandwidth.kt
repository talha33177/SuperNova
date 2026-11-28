package com.supernova.brain.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Tells full-quality ("HD voice") headset audio from old phone-call quality.
 *
 * Bluetooth headsets send their mic either as wideband speech (16 kHz, like the R-01 helmet) or as
 * narrowband speech (8 kHz, like the HOCO EQ34 earbuds), which has nothing above 4 kHz. The
 * "Hey Nova" detector was trained on full-quality audio and can't recognise narrowband speech, so
 * Nova uses the phone's own mic for "Hey Nova" with narrowband headsets.
 *
 * Measured on real recordings (16 kHz, this filter): R-01 helmet 1.36 % of the speech energy above
 * about 4 kHz, HOCO earbuds 0.016 %.
 */
class Bandwidth {
    private val highPass = highPassTaps(cutoffHz = 4_200.0, sampleRate = 16_000.0, taps = 63)
    private val history = DoubleArray(highPass.size)
    private var historyAt = 0
    private var speechEnergy = 0.0
    private var highEnergy = 0.0
    private var loudChunks = 0

    /** Feeds a chunk of 16 kHz audio. Only loud chunks (speech, not silence) count. */
    fun add(chunk: ShortArray, length: Int = chunk.size) {
        var sum = 0.0
        for (i in 0 until length) sum += chunk[i].toDouble() * chunk[i]
        val loud = length > 0 && sqrt(sum / length) > LOUD_RMS
        var high = 0.0
        for (i in 0 until length) {
            history[historyAt] = chunk[i].toDouble()
            var y = 0.0
            var j = historyAt
            for (k in highPass.indices) {
                y += highPass[k] * history[j]
                j = if (j == 0) history.size - 1 else j - 1
            }
            historyAt = (historyAt + 1) % history.size
            high += y * y
        }
        if (loud) {
            speechEnergy += sum
            highEnergy += high
            loudChunks++
        }
    }

    /** Enough speech heard to decide (about 1.5 s of 100 ms chunks). */
    val decided: Boolean get() = loudChunks >= ENOUGH_CHUNKS

    /** Share of the speech energy above about 4 kHz (0.0 to 1.0). */
    val highShare: Double get() = if (speechEnergy <= 0) 0.0 else highEnergy / speechEnergy

    /** True for old phone-call quality (nothing above 4 kHz). Only meaningful once [decided]. */
    val narrowband: Boolean get() = highShare < NARROWBAND_BELOW

    companion object {
        // Real recordings through this filter. Phone-call quality is never above 0.016 %: HOCO earbuds 0.016,
        // a real phone-call-quality R-01 link 0.001, a full one cut to phone-call quality 0.005. Full quality
        // depends on what's said: 1.36 % for the R-01 on 25 Nov, but only 0.14-0.18 % for the user's soft,
        // close voice on a good R-01 link (28 Nov), which the old line (0.2 %) called phone-call quality. Nova
        // then reopened the link, and the reopened one really was phone-call quality (0.001 %). 0.05 % sits
        // three times clear of both.
        const val NARROWBAND_BELOW = 0.0005
        private const val ENOUGH_CHUNKS = 15
        private const val LOUD_RMS = 300.0 // about -40 dBFS

        /** A windowed-sinc high-pass filter (spectral inversion of a low-pass). */
        private fun highPassTaps(cutoffHz: Double, sampleRate: Double, taps: Int): DoubleArray {
            val fc = cutoffHz / sampleRate
            val low = DoubleArray(taps) { i ->
                val m = i - taps / 2
                val sinc = if (m == 0) 2 * fc else sin(2 * PI * fc * m) / (PI * m)
                sinc * (0.54 - 0.46 * cos(2 * PI * i / (taps - 1)))
            }
            val total = low.sum()
            return DoubleArray(taps) { i -> -low[i] / total + if (i == taps / 2) 1.0 else 0.0 }
        }
    }
}
