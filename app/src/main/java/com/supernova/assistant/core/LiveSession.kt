package com.supernova.assistant.core

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.os.SystemClock
import android.util.Base64
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import com.supernova.brain.LanguageGuard
import com.supernova.brain.LiveHeard
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * One spoken conversation through Gemini Live: your voice streams to Google and Nova's voice
 * streams straight back (no separate speech recognizer, AI and voice engine), so answers come
 * faster and sound like a person. Phone actions (calls, music, weather…) come back as tool calls
 * that [onTool] carries out.
 *
 * Test version: [run] returns false if the connection or setup fails, so Nova can fall back to her
 * normal way of talking.
 */
class LiveSession(
    private val key: String,
    private val voice: String,
    private val instructions: String,
    private val viaCallAudio: Boolean,
    /** Carries out a phone action; returns what to tell Gemini (for example the weather report). */
    private val onTool: suspend (name: String, args: JsonObject) -> String,
    private val onYouSaid: (String) -> Unit,
    private val onNovaSaid: (String) -> Unit,
    /** True when what you said means you're done ("bye", "thanks", "that's all"). */
    private val isGoodbye: (String) -> Boolean,
    /** The sound of you calling her ("Hey Nova", 16 kHz), sent first so Gemini answers it too. */
    private val preRoll: ShortArray? = null,
) {
    /** The mic is recording (from [startMic] until the conversation ends). */
    @Volatile
    private var micOn = false

    /** Setup is complete, so audio can be sent; until then it waits in [pending]. */
    @Volatile
    private var ready = false

    /** Until then the mic sends silence (Nova's chime is playing). */
    @Volatile
    private var muteUntil = 0L
    private val pending = java.util.concurrent.ConcurrentLinkedQueue<ByteArray>()
    private var micThread: Thread? = null

    /**
     * Starts listening straight away, before Gemini is connected: what you say is kept and sent the moment
     * it's ready, with [preRoll] ("Hey Nova") first, so you can talk right after calling her. The mic stays
     * quiet for [muteMs] while Nova's chime plays.
     */
    fun startMic(muteMs: Long = 0) {
        if (micOn) return
        micOn = true
        muteUntil = SystemClock.elapsedRealtime() + muteMs
        preRoll?.let { samples ->
            var at = 0
            while (at < samples.size) {
                val end = minOf(samples.size, at + 640) // 40 ms pieces, like the mic's
                val bytes = ByteArray((end - at) * 2)
                for (i in at until end) {
                    bytes[(i - at) * 2] = (samples[i].toInt() and 0xFF).toByte()
                    bytes[(i - at) * 2 + 1] = (samples[i].toInt() shr 8).toByte()
                }
                pending.add(bytes)
                at = end
            }
        }
        micThread = Thread(::streamMic, "nova-live-mic").apply { start() }
    }
    private var events = Channel<JsonObject>(Channel.UNLIMITED)
    private var closed = CompletableDeferred<String>()

    /** With extras (English/Bangla transcription, faster turn-taking); false = the basic setup that's known to work. */
    private var fullSetup = true
    private var socket: WebSocket? = null
    private val playback = LinkedBlockingQueue<ByteArray>()

    @Volatile
    private var running = false

    @Volatile
    private var lastActivity = SystemClock.elapsedRealtime()

    /** Set by the end_conversation tool or by a phone action that needs the audio (a call, music). */
    @Volatile
    var endAfterThisTurn = false

    /** What you said, piece by piece as Google wrote it down, and when Nova finished speaking, in order. */
    private val heard = java.util.concurrent.ConcurrentLinkedDeque<LiveHeard>()

    /** Everything noted in [heard] so far, for deciding whether you said yes (see SendConfirmation). */
    fun timeline(): List<LiveHeard> = heard.toList()

    private fun note(event: LiveHeard) {
        heard.addLast(event)
        while (heard.size > 300) heard.pollFirst()
    }

    /** Nova's voice came in the turn so far; then [turnEnded] once Google says the turn is complete. */
    @Volatile
    private var spokeThisTurn = false

    /** Nova's turn is complete: the end of her voice is noted once it has finished playing (see [playVoice]). */
    @Volatile
    private var turnEnded = false

    private val client = OkHttpClient.Builder().readTimeout(0, TimeUnit.MILLISECONDS).pingInterval(20, TimeUnit.SECONDS).build()

    /** Runs the conversation until it ends. False if Live couldn't be reached (use normal Nova instead). */
    suspend fun run(): Boolean = connect() && converse().let { true }

    /**
     * Connects and sets up the session. Nova starts this while she's still saying hello, so it's
     * ready by the time you speak. False if Live couldn't be reached.
     */
    suspend fun connect(): Boolean {
        fullSetup = !basicSetupOnly
        if (attempt()) return true
        // No internet, or no answer: give up now (normal Nova takes over) rather than wait another 5 s.
        if (!fullSetup || !closed.isCompleted) return false.also { client.dispatcher.executorService.shutdown() }
        // Google refused the extra settings: try once more with the basic ones, and keep using those.
        EventLog.add("LIVE", "Trying again with the basic settings")
        fullSetup = false
        events = Channel(Channel.UNLIMITED)
        closed = CompletableDeferred()
        val ok = attempt()
        if (ok) basicSetupOnly = true else client.dispatcher.executorService.shutdown()
        return ok
    }

    private suspend fun attempt(): Boolean {
        val request = Request.Builder()
            .url("wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=$key")
            .build()
        val connectedAt = SystemClock.elapsedRealtime()
        val events = events
        val closed = closed
        socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(setupMessage())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val event = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
                // Noted here, as it arrives: a phone action waiting for your "yes" can't wait for the event loop.
                (event["serverContent"] as? JsonObject)?.let { content ->
                    (content["inputTranscription"] as? JsonObject)?.text()?.let { note(LiveHeard.You(SystemClock.elapsedRealtime(), it)) }
                    if (content["modelTurn"] != null) spokeThisTurn = true
                    if ((content["turnComplete"] as? JsonPrimitive)?.booleanOrNull == true && spokeThisTurn) {
                        spokeThisTurn = false
                        turnEnded = true
                    }
                }
                events.trySend(event)
            }

            override fun onMessage(webSocket: WebSocket, bytes: okio.ByteString) = onMessage(webSocket, bytes.utf8())

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                closed.complete("failed: ${t.message}" + (response?.let { " (${it.code})" } ?: ""))
                events.close()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                closed.complete("closed: $code $reason")
                events.close()
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                EventLog.add("LIVE", "Google is closing the session: $code $reason")
                webSocket.close(1000, null)
            }
        })

        // Wait for setupComplete (or a failure) before streaming anything.
        val ready = withTimeoutOrNull(5_000) {
            for (event in events) if ("setupComplete" in event) {
                ready = true // what the mic kept while connecting goes out now
                return@withTimeoutOrNull true
            }
            false
        } == true
        if (!ready) {
            EventLog.add("LIVE", "Couldn't start Gemini Live: ${if (closed.isCompleted) closed.await() else "no answer in 5 s"}")
            socket?.cancel()
            return false
        }
        EventLog.add(
            "LIVE",
            "Connected in ${SystemClock.elapsedRealtime() - connectedAt} ms (model $MODEL, voice $voice" + if (fullSetup) ")" else ", basic settings)",
        )
        return true
    }

    /** Streams your voice and plays Nova's until the conversation ends. Call after [connect] returned true. */
    suspend fun converse() {
        running = true
        lastActivity = SystemClock.elapsedRealtime()
        startMic() // already on after "Hey Nova" (instant start); otherwise from now
        val speaker = Thread(::playVoice, "nova-live-voice").apply { start() }
        var youText = StringBuilder()
        var novaText = StringBuilder()
        var youStoppedAt = 0L
        var firstAudioThisTurn = true
        var wrongLanguageThisTurn = false
        try {
            while (running) {
                // 15 s of real silence ends the conversation: counted from when Nova finished speaking
                // (her words play later than they arrive) or you last spoke, whichever is later.
                val event = withTimeoutOrNull(1_000) { events.receiveCatching().getOrNull() }
                if (event == null) {
                    if (closed.isCompleted) break
                    val quietSince = maxOf(lastActivity, speakingUntil, lastVoiceAt)
                    if (SystemClock.elapsedRealtime() - quietSince > SILENCE_ENDS_MS && playback.isEmpty()) {
                        EventLog.add("LIVE", "Nothing more was said for 15 s, so the conversation ends")
                        break
                    }
                    continue
                }
                event["toolCall"]?.jsonObject?.let { call -> answerTools(call) }
                val content = event["serverContent"]?.jsonObject ?: continue
                content["inputTranscription"]?.jsonObject?.text()?.let {
                    youText.append(it)
                    youStoppedAt = SystemClock.elapsedRealtime()
                    lastActivity = youStoppedAt
                }
                content["outputTranscription"]?.jsonObject?.text()?.let { piece ->
                    novaText.append(piece)
                    // English and Bangla only. If she starts in another language anyway (it happened with
                    // Spanish), stop her at once and ask her to say it again in English.
                    if (!wrongLanguageThisTurn && !LanguageGuard.allowed(novaText.toString())) {
                        wrongLanguageThisTurn = true
                        playback.clear()
                        flushSpeaker = true
                        EventLog.add("LIVE", "Nova started in another language (\"${novaText.toString().trim()}\"), so she was stopped and asked again in English")
                        socket?.send("""{"realtimeInput":{"text":"(Say that again in English. Only ever speak English or Bangla.)"}}""")
                    }
                }
                content["modelTurn"]?.jsonObject?.get("parts")?.let { parts ->
                    for (part in parts as JsonArray) {
                        val data = (part as? JsonObject)?.get("inlineData")?.jsonObject?.get("data") as? JsonPrimitive ?: continue
                        if (wrongLanguageThisTurn) continue // don't play the rest of a wrong-language answer
                        val heardAt = maxOf(lastVoiceAt, youStoppedAt)
                        if (firstAudioThisTurn && heardAt > 0) {
                            EventLog.add("LIVE", "Nova started answering ${SystemClock.elapsedRealtime() - heardAt} ms after she heard you")
                        }
                        firstAudioThisTurn = false
                        playback.put(Base64.decode(data.content, Base64.DEFAULT))
                        lastActivity = SystemClock.elapsedRealtime()
                    }
                }
                if (content["interrupted"]?.let { (it as? JsonPrimitive)?.booleanOrNull } == true) {
                    playback.clear() // you talked over her: stop speaking at once
                    flushSpeaker = true
                    EventLog.add("LIVE", "You talked over Nova, so she stopped")
                }
                if (content["turnComplete"]?.let { (it as? JsonPrimitive)?.booleanOrNull } == true) {
                    if (youText.isNotBlank()) {
                        EventLog.add("LIVE", "You said: \"${youText.toString().trim()}\"")
                        onYouSaid(youText.toString().trim())
                        // Only you end the conversation ("bye", "thanks", "that's all"), never Gemini.
                        if (isGoodbye(youText.toString())) endAfterThisTurn = true
                    }
                    if (novaText.isNotBlank()) {
                        EventLog.add("LIVE", "Nova said: \"${novaText.toString().trim()}\"")
                        onNovaSaid(novaText.toString().trim())
                    }
                    youText = StringBuilder()
                    novaText = StringBuilder()
                    firstAudioThisTurn = true
                    wrongLanguageThisTurn = false
                    youStoppedAt = 0
                    lastActivity = SystemClock.elapsedRealtime()
                    if (endAfterThisTurn) {
                        waitUntilSpoken()
                        break
                    }
                }
            }
        } finally {
            running = false
            micOn = false
            micThread?.join(1_000)
            speaker.join(3_000)
            socket?.close(1000, "done")
            client.dispatcher.executorService.shutdown()
        }
    }

    /** Closes a connection that won't be used (for example the greeting was interrupted). */
    fun cancel() {
        running = false
        micOn = false
        socket?.cancel()
        client.dispatcher.executorService.shutdown()
    }

    private suspend fun answerTools(call: JsonObject) {
        val responses = buildJsonArray {
            for (fc in (call["functionCalls"] as? JsonArray).orEmpty()) {
                val f = fc as? JsonObject ?: continue
                val name = (f["name"] as? JsonPrimitive)?.contentOrNull ?: continue
                val args = f["args"] as? JsonObject ?: JsonObject(emptyMap())
                val result = runCatching { onTool(name, args) }.getOrElse { "That didn't work: ${it.message}" }
                EventLog.add("LIVE", "Action $name → $result")
                addJsonObject {
                    (f["id"] as? JsonPrimitive)?.contentOrNull?.let { put("id", it) }
                    put("name", name)
                    putJsonObject("response") { put("result", result) }
                }
            }
        }
        socket?.send(buildJsonObject { putJsonObject("toolResponse") { put("functionResponses", responses) } }.toString())
        lastActivity = SystemClock.elapsedRealtime()
    }

    /** Streams the mic to Google in 40 ms pieces. */
    @SuppressLint("MissingPermission") // Nova mode only runs with the mic permission
    private fun streamMic() {
        val rate = 16_000
        val minBuffer = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        // Call-style processing with the echo canceller, so Nova doesn't hear (and interrupt) herself.
        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBuffer, rate),
        )
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            EventLog.add("LIVE", "Couldn't open the mic")
            recorder.release()
            running = false
            micOn = false
            return
        }
        val echo = if (AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(recorder.audioSessionId)?.apply { enabled = true } else null
        val chunk = ByteArray(rate * 2 / 25) // 40 ms
        var flushed = false
        recorder.startRecording()
        try {
            while (micOn) {
                val read = recorder.read(chunk, 0, chunk.size)
                if (read <= 0) continue
                val now = SystemClock.elapsedRealtime()
                // On the phone speaker her voice would come back into the mic, so the mic is quiet while she
                // speaks. A Bluetooth headset removes that echo itself, so there you can talk over her.
                if (now < muteUntil || (!viaCallAudio && (now < speakingUntil || playback.isNotEmpty()))) {
                    java.util.Arrays.fill(chunk, 0, read, 0) // Nova's chime or voice is playing: send silence
                } else {
                    var sum = 0.0
                    var i = 0
                    while (i + 1 < read) {
                        val v = ((chunk[i + 1].toInt() shl 8) or (chunk[i].toInt() and 0xFF)).toShort().toDouble()
                        sum += v * v
                        i += 2
                    }
                    val rms = if (read > 1) kotlin.math.sqrt(sum / (read / 2)) else 0.0
                    if (rms > 500) lastVoiceAt = now
                    VoiceLevel.heard(VoiceLevel.fromRms(rms)) // her mark moves with your voice
                }
                if (!ready) {
                    // Gemini isn't connected yet: keep what you say (up to 10 s) and send it when it is.
                    pending.add(chunk.copyOf(read))
                    while (pending.size > 250) pending.poll()
                    continue
                }
                if (!flushed) {
                    flushed = true
                    val waiting = pending.size
                    while (true) sendAudio(pending.poll() ?: break)
                    if (waiting > 0) EventLog.add("LIVE", "Sent ${waiting * 40} ms of what you said while Gemini connected${if (preRoll != null) ", \"Hey Nova\" first" else ""}")
                }
                sendAudio(chunk.copyOf(read))
            }
        } finally {
            echo?.release()
            recorder.stop()
            recorder.release()
        }
    }

    private fun sendAudio(bytes: ByteArray) {
        val data = Base64.encodeToString(bytes, Base64.NO_WRAP)
        socket?.send("""{"realtimeInput":{"audio":{"data":"$data","mimeType":"audio/pcm;rate=16000"}}}""")
    }

    @Volatile
    private var flushSpeaker = false

    /** While Nova speaks (and a moment after), the mic sends silence: no echo of her own voice. */
    @Volatile
    private var speakingUntil = 0L
    private var framesWritten = 0L

    /** When your voice was last heard (the mic was loud while Nova was quiet), to time her answers. */
    @Volatile
    private var lastVoiceAt = 0L

    /** Plays Nova's voice (24 kHz) as it arrives, through the headset's call audio if it's open. */
    private fun playVoice() {
        val rate = 24_000
        val minBuffer = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(if (viaCallAudio) AudioAttributes.USAGE_VOICE_COMMUNICATION else AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(maxOf(minBuffer, rate))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        track.play()
        try {
            while (running || playback.isNotEmpty()) {
                // Her turn is over and her last word has played (plus the echo tail): from now on, what you say
                // is your answer to it.
                if (turnEnded && playback.isEmpty() && SystemClock.elapsedRealtime() >= speakingUntil) {
                    turnEnded = false
                    note(LiveHeard.NovaDone(SystemClock.elapsedRealtime()))
                }
                if (flushSpeaker) {
                    track.pause()
                    track.flush()
                    track.play()
                    flushSpeaker = false
                    VoiceLevel.stopPlaying()
                }
                val data = playback.poll(100, TimeUnit.MILLISECONDS) ?: continue
                track.write(data, 0, data.size)
                framesWritten += data.size / 2
                // Until her words have played (plus a short tail), the mic sends silence so she doesn't hear herself.
                val buffered = (framesWritten - (track.playbackHeadPosition.toLong() and 0xFFFFFFFFL)).coerceAtLeast(0)
                speakingUntil = SystemClock.elapsedRealtime() + buffered * 1000 / rate + ECHO_TAIL_MS
                VoiceLevel.playing(data, data.size, buffered * 1000 / rate, rate) // her mark moves as she speaks
            }
            Thread.sleep(300) // let the last words play out
        } finally {
            track.stop()
            track.release()
        }
    }

    private suspend fun waitUntilSpoken() {
        withTimeoutOrNull(8_000) { while (playback.isNotEmpty()) kotlinx.coroutines.delay(100) }
    }

    private fun JsonObject.text(): String? = (this["text"] as? JsonPrimitive)?.contentOrNull

    private fun setupMessage(): String = buildJsonObject {
        putJsonObject("setup") {
            put("model", "models/$MODEL")
            putJsonObject("generationConfig") {
                putJsonArray("responseModalities") { add(JsonPrimitive("AUDIO")) }
                putJsonObject("speechConfig") {
                    putJsonObject("voiceConfig") { putJsonObject("prebuiltVoiceConfig") { put("voiceName", voice) } }
                }
            }
            putJsonObject("systemInstruction") { putJsonArray("parts") { addJsonObject { put("text", instructions) } } }
            putJsonArray("tools") { addJsonObject { put("functionDeclarations", tools()) } }
            if (fullSetup) {
                // Let you finish. Measured over 58 conversations (24–27 Nov 2026) with 0.6 s of silence ending your
                // turn and 0.1 s of sound starting one: 37 % of your turns stopped mid-sentence ("Play a random",
                // "But I saw an issue with our"), 124 of 333 were one or two words (often wind or noise), and Nova
                // was cut off 102 times. Her answers started 0.16 s after you stopped (median), so there's room to
                // wait: now a turn ends after 0.9 s of silence, and a sound must last 0.3 s, and start less easily,
                // to count as you talking. tools/live/conversation-stats.sh measures the effect.
                putJsonObject("realtimeInputConfig") {
                    putJsonObject("automaticActivityDetection") {
                        put("disabled", false)
                        put("startOfSpeechSensitivity", "START_SENSITIVITY_LOW")
                        put("endOfSpeechSensitivity", "END_SENSITIVITY_HIGH")
                        put("prefixPaddingMs", 300)
                        put("silenceDurationMs", 900)
                    }
                }
                // Write down what you say as English or Bangla only, never as other languages.
                putJsonObject("inputAudioTranscription") { putJsonArray("languageCodes") { add(JsonPrimitive("en-US")); add(JsonPrimitive("bn-BD")) } }
            } else {
                putJsonObject("inputAudioTranscription") {}
            }
            putJsonObject("outputAudioTranscription") {}
        }
    }.toString()

    /**
     * The phone actions Gemini may ask for (Gemini's own schema format). On gemini-3.8-live, actions don't
     * make Gemini wait by default (it can talk on before the phone answers), so the ones that send something
     * to someone are marked [blocking]: Gemini waits for the phone's answer, such as "NOT SENT YET, read
     * this out". Only in the full setup, so the basic one stays exactly as it was known to work.
     */
    private fun tools(): JsonArray = buildJsonArray {
        fun tool(
            name: String,
            description: String,
            vararg params: Triple<String, String, Boolean>,
            enums: Map<String, List<String>> = emptyMap(),
            ints: Set<String> = emptySet(),
            blocking: Boolean = false,
        ) {
            addJsonObject {
                put("name", name)
                put("description", description)
                if (blocking && fullSetup) put("behavior", "BLOCKING")
                if (params.isNotEmpty()) {
                    putJsonObject("parameters") {
                        put("type", "OBJECT")
                        putJsonObject("properties") {
                            for ((p, desc, _) in params) {
                                putJsonObject(p) {
                                    put("type", if (p in ints) "INTEGER" else "STRING")
                                    put("description", desc)
                                    enums[p]?.let { values -> putJsonArray("enum") { values.forEach { add(JsonPrimitive(it)) } } }
                                }
                            }
                        }
                        val required = params.filter { it.third }.map { it.first }
                        if (required.isNotEmpty()) putJsonArray("required") { required.forEach { add(JsonPrimitive(it)) } }
                    }
                }
            }
        }
        tool("call_contact", "Phone a contact.", Triple("name", "The contact's name as the user said it", true), Triple("sim", "SIM 1 or 2, only if the user said one", false), ints = setOf("sim"))
        tool("media_control", "Control the music.", Triple("action", "What to do", true), enums = mapOf("action" to listOf("play", "pause", "next", "previous", "restart")))
        tool("play_music", "Play a song, artist or playlist.", Triple("query", "What to play", true))
        tool("set_volume", "Turn the volume up or down.", Triple("direction", "up or down", true), enums = mapOf("direction" to listOf("up", "down")))
        tool(
            "get_weather",
            "Get the weather: now and today, or the forecast for tomorrow, another day or the next 7 days. Without a place it " +
                "uses the user's current location automatically: never ask where they are.",
            Triple("place", "A city or area, ONLY if the user named one", false),
            Triple("day", "Leave it out for now and today; tomorrow, a weekday like friday, YYYY-MM-DD, or week", false),
        )
        tool(
            "web_search",
            "Search the web for anything you don't know for sure or that changes: news, sports scores, prices, opening hours, " +
                "people, places, events. Returns what the web says; tell the user in your own words.",
            Triple("query", "What to search for, with the names, place and date that matter", true),
            blocking = true,
        )
        tool("set_reminder", "Set a reminder. Give minutes_from_now or time.", Triple("text", "What to remind about", true), Triple("minutes_from_now", "Minutes from now", false), Triple("time", "24-hour HH:MM", false), ints = setOf("minutes_from_now"))
        tool("set_timer", "Start a countdown timer.", Triple("minutes", "How many minutes", true), ints = setOf("minutes"))
        tool(
            "read_messages",
            "Get the user's new messages, to read them aloud word for word (never summarise or guess what they mean). " +
                "Call it again to hear more when it says more are waiting.",
        )
        tool("navigate", "Start Google Maps directions.", Triple("place", "Where to, as the user said it (home, the office, a place)", true))
        tool("stop_navigation", "Stop Google Maps directions (stop the navigation, close the map, or the user arrived).")
        tool("check_traffic", "Compare routes to a place with live traffic.", Triple("place", "Where to", true))
        tool("get_battery", "Get the phone's battery level.")
        tool("remember_fact", "Save a NEW lasting fact about the user.", Triple("fact", "One short sentence in their words", true))
        tool(
            "forget_fact",
            "Forget one saved fact that's wrong, out of date, or that the user asked you to forget. For a correction, " +
                "also call remember_fact with the new fact.",
            Triple("fact", "The saved fact, copied exactly from what you know", true),
        )
        // These send something to another person. The phone sends nothing on the first call: it answers with the
        // exact words to read out. Only a second call, after the user said yes, sends what was read out.
        val twoSteps = " Call it as soon as the user asks: the phone replies with the exact words and recipient to read out " +
            "word for word. Then ask \"Shall I send it?\" and call it again only after a clear yes."
        tool(
            "send_text",
            "Send an SMS to a contact.$twoSteps",
            Triple("contact", "The contact's name as the user said it", true), Triple("text", "The message", true),
            blocking = true,
        )
        tool(
            "reply_to_message",
            "Reply to the message Nova just read aloud.$twoSteps",
            Triple("text", "The reply, in the user's words", true),
            blocking = true,
        )
        tool(
            "share_location",
            "Text the user's current location (a map link) to a contact.$twoSteps",
            Triple("contact", "The contact's name as the user said it", true),
            blocking = true,
        )
        tool(
            "send_busy_reply",
            "Send the user's polite message (\"I'm SuperNova, their AI assistant; they're riding and will text back soon\") to whoever " +
                "sent the message just read, or, just after a missed call, to the caller by SMS (the phone knows which). Use it when " +
                "the user says send the busy message, tell them I'm riding, or send a professional or AI reply.$twoSteps",
            Triple("note", "Anything extra the user wants to add, in their words (e.g. I'll call after 6)", false),
            blocking = true,
        )
        tool("call_back", "Call back whoever's call the user missed most recently (\"call them back\", \"return the call\").")
        tool("who_called", "Get the user's missed calls from the last day, to tell them who called.")
        tool(
            "recall",
            "Look back at earlier days, Nova's diary and past conversations, when the user asks what they said, did or planned " +
                "before and it isn't in what you already know. Give a topic, or a day, or both.",
            Triple("query", "A topic or name to look for, e.g. Karim or Cox's Bazar", false),
            Triple("date", "One day as YYYY-MM-DD, e.g. for last Tuesday", false),
        )
        tool(
            "get_calendar",
            "Get the user's calendar (Samsung Calendar and the others on the phone): what's on today or tomorrow, their " +
                "next meeting, or whether they're free.",
            Triple("day", "today, tomorrow, next (only the next event), or one day as YYYY-MM-DD; leave it out for what's coming up", false),
        )
        tool("save_note", "Save a short note.", Triple("text", "The note", true))
        tool("read_notes", "Get the user's saved notes, to read them aloud.")
        tool("list_reminders", "Get the user's upcoming reminders and timers.")
        tool("cancel_reminders", "Cancel ALL reminders and timers.")
        tool("cancel_reminder", "Cancel one reminder.", Triple("about", "A word from that reminder, like fuel", true))
        tool(
            "emergency",
            "The user is in danger or had an accident: texts their location to their emergency contacts and calls the first. " +
                "Ask once \"Shall I alert your emergency contacts?\" unless they clearly asked for it.",
            blocking = true,
        )
    }

    companion object {
        const val MODEL = "gemini-3.8-live"

        /** Google refused the extra settings once: use the basic ones from then on (until the app restarts). */
        @Volatile
        private var basicSetupOnly = false
        private const val SILENCE_ENDS_MS = 15_000L
        private const val ECHO_TAIL_MS = 350L

        /** Female Gemini voices, for Settings. */
        val VOICES = listOf("Leda", "Aoede", "Kore", "Zephyr")
    }
}
