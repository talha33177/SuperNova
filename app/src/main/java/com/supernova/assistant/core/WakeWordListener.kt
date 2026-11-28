package com.supernova.assistant.core

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig

/**
 * Listens through the phone's own mic for "Hey Nova" and the other wake phrases in
 * assets/kws/keywords.txt. It runs fully offline on the phone (sherpa-onnx), so no audio leaves
 * it. When it hears a phrase, it stops, frees the mic, and calls [onWake] with the phrase
 * (for example "GOOD_MORNING_NOVA").
 */
class WakeWordListener(private val context: Context, private val onWake: (String) -> Unit) {
    private var spotter: KeywordSpotter? = null
    private var thread: Thread? = null

    @Volatile
    private var listening = false

    /** Which mic the recording comes from, for the log ("the phone mic" or "the headset mic"). */
    @Volatile
    var micName = "the phone mic"

    val isListening: Boolean get() = listening

    /**
     * The phone's own mic without the call processing (VOICE_RECOGNITION, no echo canceller): for the "Hey
     * Nova" test's comparison. Takes effect the next time listening starts.
     */
    @Volatile
    var plainPhoneMic = false

    /**
     * When the mic last gave audio at all, and when that audio last had any sound in it
     * (SystemClock.elapsedRealtime), so Nova's check can tell a stalled or dead mic (all zeros) and fix it.
     */
    @Volatile
    var lastAudioAt = 0L
        private set

    @Volatile
    var lastSoundAt = 0L
        private set

    /** The sound of the wake phrase just heard (the last 1.6 s), for Gemini Live to hear too; taken once. */
    @Volatile
    private var wakeAudio: ShortArray? = null

    fun takeWakeAudio(): ShortArray? = wakeAudio.also { wakeAudio = null }

    /** Called (once) if the mic only gives silence: Android started Nova without mic access. */
    @Volatile
    var onSilentMic: (() -> Unit)? = null

    /**
     * Called (once per start) with the headset mic's measured quality: true for phone-call quality,
     * which "Hey Nova" can't use.
     */
    @Volatile
    var onMicQuality: ((narrowband: Boolean) -> Unit)? = null

    /**
     * Called (once per start) with the phone's own mic measured quality, true for phone-call quality. On 28 Nov
     * its call-processed source came back that way after a conversation: the user's clear "Hey Nova" (a speech
     * recognizer wrote "hey nova") had 0.2–0.6 % of its energy above 4 kHz, and the detector missed it at every
     * setting, while room sound through the same mic had 2–40 %.
     */
    @Volatile
    var onPhoneMicQuality: ((narrowband: Boolean) -> Unit)? = null

    fun start() {
        if (listening) return
        listening = true
        lastAudioAt = android.os.SystemClock.elapsedRealtime()
        lastSoundAt = lastAudioAt
        thread = Thread(::listen, "nova-wake-word").apply { start() }
    }

    /** Stops listening and waits until the mic is free. */
    fun stop() {
        listening = false
        thread?.let { if (it !== Thread.currentThread()) it.join(2_000) }
        thread = null
    }

    fun release() {
        stop()
        spotter?.release()
        spotter = null
    }

    @SuppressLint("MissingPermission") // Nova mode only runs once the mic permission is granted
    private fun listen() {
        val kws = try {
            spotter ?: KeywordSpotter(context.assets, config()).also { spotter = it }
        } catch (e: Throwable) {
            EventLog.add("WAKE", "Couldn't load the wake-word engine: ${e.message}")
            listening = false
            return
        }
        val headset = micName.contains("headset")
        // The same settings for the phone and the headset: tested on a real helmet recording, a bigger
        // "boost" (2.0 or more) made the detector miss "Hey Nova" completely.
        val stream = kws.createStream("")
        val minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        // Phone mic: VOICE_COMMUNICATION turns on the phone's call-style processing, so the echo
        // canceller can remove music from the speaker. Headset: the helmet already cleans up its own
        // mic, and the phone's call processing on top can distort the voice, so use the plain speech source.
        // The "Hey Nova" test can try the phone's mic plain too, to compare (28 Nov: misses on the phone's mic).
        val plain = !headset && plainPhoneMic
        val recorder = AudioRecord(
            if (headset || plain) MediaRecorder.AudioSource.VOICE_RECOGNITION else MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBuffer, SAMPLE_RATE),
        )
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            EventLog.add("WAKE", "Couldn't open $micName for \"Hey Nova\"")
            recorder.release()
            stream.release()
            listening = false
            return
        }
        val echoCanceller = if (!headset && !plain && AcousticEchoCanceler.isAvailable()) {
            AcousticEchoCanceler.create(recorder.audioSessionId)?.apply { enabled = true }
        } else {
            null
        }
        val chunk = ShortArray(SAMPLE_RATE / 10) // 100 ms of audio at a time
        var heard: String? = null
        var micChecked = false
        var loudest = 0
        var loudBurst = false
        var quietAfterLoud = 0
        var lastMissAt = 0L
        var samplesSeen = 0
        val recent = ShortArray(SAMPLE_RATE * 10) // the last 10 seconds, saved for checking what the detector heard
        var recentAt = 0
        var recentFull = false
        var levelPeak = 0
        var levelSum = 0.0
        var levelCount = 0
        // Every start: is the mic full quality? Phone-call quality can't be recognised (see Bandwidth).
        val quality = com.supernova.brain.audio.Bandwidth()
        recorder.startRecording()
        EventLog.add(
            "WAKE",
            "Listening for \"Hey Nova\" through $micName" + when {
                plain -> " (plain: no call processing, no echo cancelling)"
                echoCanceller?.enabled == true -> " (echo cancelling on)"
                else -> " (no echo cancelling on this phone)"
            },
        )
        try {
            while (listening && heard == null) {
                val read = recorder.read(chunk, 0, chunk.size)
                if (read <= 0) continue
                WakeTestRecorder.feed(chunk, read) // during the "Hey Nova" test, everything the mic gives the detector
                val readAt = android.os.SystemClock.elapsedRealtime()
                lastAudioAt = readAt
                for (i in 0 until read) if (chunk[i].toInt() != 0) {
                    lastSoundAt = readAt
                    break
                }
                val sumBefore = levelSum
                for (i in 0 until read) {
                    recent[recentAt] = chunk[i]
                    recentAt = (recentAt + 1) % recent.size
                    if (recentAt == 0) recentFull = true
                    val v = kotlin.math.abs(chunk[i].toInt())
                    levelPeak = maxOf(levelPeak, v)
                    levelSum += v.toDouble() * v
                }
                levelCount += read
                // Her mark, if it's on screen, ripples a little when the mic hears you, even before "Hey Nova".
                VoiceLevel.heard(0.6f * VoiceLevel.fromRms(kotlin.math.sqrt((levelSum - sumBefore) / read)))
                // Measured on the first 1.5 s of sound (speech, or anything loud): the path's quality, whoever talks.
                if (!quality.decided) {
                    quality.add(chunk, read)
                    if (quality.decided) {
                        val share = "%.3f".format(quality.highShare * 100)
                        if (headset) {
                            EventLog.add("WAKE", "Headset mic quality: $share % above 4 kHz (${if (quality.narrowband) "phone-call quality" else "full quality"})")
                            onMicQuality?.invoke(quality.narrowband)
                        } else {
                            // The phone's mic has a stricter line than headsets (see PHONE_NARROWBAND_BELOW).
                            val thin = quality.highShare < PHONE_NARROWBAND_BELOW
                            EventLog.add(
                                "WAKE",
                                "Phone mic quality (${if (plain) "plain" else "call processing"}): $share % above 4 kHz (${if (thin) "phone-call quality" else "full quality"})",
                            )
                            onPhoneMicQuality?.invoke(thin)
                        }
                    }
                }
                if (levelCount >= SAMPLE_RATE * 20) { // every 20 seconds: how loud the mic is
                    EventLog.add("WAKE", "Mic level: peak ${dbfs(levelPeak.toDouble())} dB, average ${dbfs(kotlin.math.sqrt(levelSum / levelCount))} dB")
                    // Loud speech but no "Hey Nova" in these 20 s: keep the last 10 s, to check what was missed.
                    if (dbfs(levelPeak.toDouble()) > -35) saveRecent(recent, recentAt, recentFull)
                    levelPeak = 0; levelSum = 0.0; levelCount = 0
                }
                // Something loud (speech) that ended 1.5 s ago without waking Nova: keep the 10 s around it with its
                // time (wake-miss-HHmmss.wav), so each missed "Hey Nova" can be replayed on the PC. (Saving every 20 s
                // instead often cut the words off, 27 Nov.)
                var chunkPeak = 0
                for (i in 0 until read) chunkPeak = maxOf(chunkPeak, kotlin.math.abs(chunk[i].toInt()))
                if (chunkPeak > LOUD_PEAK) {
                    loudBurst = true
                    quietAfterLoud = 0
                } else if (loudBurst && ++quietAfterLoud >= 15) {
                    loudBurst = false
                    if (readAt - lastMissAt > 5_000) {
                        lastMissAt = readAt
                        saveRecent(recent, recentAt, recentFull, asMiss = true)
                    }
                }
                if (!micChecked) {
                    for (i in 0 until read) loudest = maxOf(loudest, kotlin.math.abs(chunk[i].toInt()))
                    samplesSeen += read
                    if (samplesSeen >= SAMPLE_RATE * 3) {
                        micChecked = true
                        if (loudest == 0) onSilentMic?.invoke() // 3 seconds of perfect silence: the mic is blocked
                    }
                }
                // Headset audio goes to the detector at a fixed half volume. The automatic gain used before (up to 6x,
                // changing every 100 ms) made it miss "Hey Nova" on a clean R-01 helmet recording at every setting:
                // the volume jumps inside a word distort it. Measured on the real recordings with tools/kws/GainTest.java
                // (27 Nov 2026): R-01 full quality 0 of 1 with that gain, 1 of 1 at a fixed gain; HOCO earbuds 1 of 3
                // with it, 2 of 3 at half volume; no false wake-ups on speech without the phrase. The R-01 still
                // catches "Hey Nova" at a tenth of its volume, so soft speech has plenty of room. The phone's own mic
                // never had a gain and works, so it stays untouched.
                val gain = if (headset) HEADSET_GAIN else 1f
                stream.acceptWaveform(FloatArray(read) { (chunk[it] * gain / 32768f).coerceIn(-1f, 1f) }, SAMPLE_RATE)
                while (heard == null && kws.isReady(stream)) {
                    kws.decode(stream)
                    val keyword = kws.getResult(stream).keyword
                    if (keyword.isNotBlank()) {
                        kws.reset(stream)
                        heard = keyword
                    }
                }
            }
        } finally {
            echoCanceller?.release()
            saveRecent(recent, recentAt, recentFull, asHit = heard != null)
            recorder.stop()
            recorder.release()
            stream.release()
        }
        listening = false
        heard?.let { phrase ->
            // The phrase itself: the last 1.6 s (it's heard about half a second after you finish saying it).
            val keep = SAMPLE_RATE * 16 / 10
            val all = if (recentFull) recent.copyOfRange(recentAt, recent.size) + recent.copyOfRange(0, recentAt) else recent.copyOfRange(0, recentAt)
            wakeAudio = all.copyOfRange(maxOf(0, all.size - keep), all.size)
            EventLog.add("WAKE", "Heard \"${phrase.replace('_', ' ').lowercase()}\"")
            onWake(phrase)
        }
    }

    private fun dbfs(value: Double): Int = if (value < 1) -96 else (20 * kotlin.math.log10(value / 32768)).toInt()

    /**
     * Saves the last 10 seconds the detector heard as files/wake-last.wav, so a missed "Hey Nova"
     * can be checked: was it loud enough, was the audio clear?
     */
    private fun saveRecent(recent: ShortArray, at: Int, full: Boolean, asMiss: Boolean = false, asHit: Boolean = false) {
        runCatching {
            val samples = if (full) recent.copyOfRange(at, recent.size) + recent.copyOfRange(0, at) else recent.copyOfRange(0, at)
            if (samples.isEmpty()) return
            val data = java.nio.ByteBuffer.allocate(44 + samples.size * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            data.put("RIFF".toByteArray()).putInt(36 + samples.size * 2).put("WAVEfmt ".toByteArray())
            data.putInt(16).putShort(1).putShort(1).putInt(SAMPLE_RATE).putInt(SAMPLE_RATE * 2).putShort(2).putShort(16)
            data.put("data".toByteArray()).putInt(samples.size * 2)
            samples.forEach { data.putShort(it) }
            java.io.File(context.filesDir, "wake-last.wav").writeBytes(data.array())
            // Each catch too (the last 5), to compare what the mic gave when "Hey Nova" worked with when it didn't.
            if (asHit) {
                val name = "wake-hit-" + java.text.SimpleDateFormat("HHmmss", java.util.Locale.US).format(java.util.Date()) + ".wav"
                java.io.File(context.filesDir, name).writeBytes(data.array())
                context.filesDir.listFiles { f -> f.name.startsWith("wake-hit-") }.orEmpty()
                    .sortedByDescending { it.lastModified() }.drop(MISSES_KEPT).forEach { it.delete() }
            }
            if (asMiss) {
                val name = "wake-miss-" + java.text.SimpleDateFormat("HHmmss", java.util.Locale.US).format(java.util.Date()) + ".wav"
                java.io.File(context.filesDir, name).writeBytes(data.array())
                EventLog.add("WAKE", "Loud speech through $micName but no \"Hey Nova\": saved the last 10 s as $name")
                context.filesDir.listFiles { f -> f.name.startsWith("wake-miss-") }.orEmpty()
                    .sortedByDescending { it.lastModified() }.drop(MISSES_KEPT).forEach { it.delete() }
            }
        }
    }

    private fun config() = KeywordSpotterConfig().apply {
        featConfig = FeatureConfig().apply {
            sampleRate = SAMPLE_RATE
            featureDim = 80
        }
        modelConfig = OnlineModelConfig().apply {
            // The same model files sherpa-onnx's own Android demo uses with this version. (The
            // "mobile" variant crashed the engine with a frame-size mismatch.)
            transducer = OnlineTransducerModelConfig().apply {
                encoder = "kws/encoder-epoch-12-avg-2-chunk-16-left-64.onnx"
                decoder = "kws/decoder-epoch-12-avg-2-chunk-16-left-64.onnx"
                joiner = "kws/joiner-epoch-12-avg-2-chunk-16-left-64.onnx"
            }
            tokens = "kws/tokens.txt"
            modelType = "zipformer2"
            numThreads = 1
            provider = "cpu"
        }
        keywordsFile = "kws/keywords.txt"
        keywordsScore = 1.5f
        keywordsThreshold = 0.25f
        numTrailingBlanks = 1
        maxActivePaths = 4
    }

    private companion object {
        const val SAMPLE_RATE = 16_000

        /** Headset audio goes to the detector at this fixed volume (see the measurements where it's used). */
        const val HEADSET_GAIN = 0.5f

        /** Recent "loud speech, no Hey Nova" clips kept on the phone (10 s each, about 320 KB). */
        const val MISSES_KEPT = 5

        /**
         * The phone's own mic counts as phone-call quality below this share of energy above 4 kHz: its thin state
         * measured 0.16–0.56 % (28 Nov), room sound through it 2–40 %; headsets use Bandwidth's 0.2 % (R-01 1.36 %,
         * HOCO 0.016 %). A false alarm only moves "Hey Nova" to the plain mic, which detectors normally use.
         */
        const val PHONE_NARROWBAND_BELOW = 0.008

        /** A 100 ms chunk with a peak above this (about -35 dBFS) counts as speech for saving misses. */
        const val LOUD_PEAK = 580
    }
}
