package com.supernova.assistant.core

import android.content.Context
import com.supernova.brain.SimMemory
import com.supernova.brain.audio.MicRecord
import com.supernova.brain.ai.Presets
import com.supernova.brain.ai.Provider

/** Nova's settings, kept on the phone. AI keys are stored encrypted (see [SecretStore]). */
object NovaSettings {
    /** The free AI services Nova can use, in the order she tries them. */
    val AI_SERVICES = listOf("Groq", "Gemini", "OpenRouter")

    /** The TomTom traffic key is kept like the AI keys (encrypted), under this name. */
    const val TRAFFIC_SERVICE = "TomTom"

    fun aiKey(context: Context, service: String): String? = SecretStore(context).get("ai.$service")

    /** Saves the key for [service], or removes it when [key] is null or blank. */
    fun setAiKey(context: Context, service: String, key: String?) {
        SecretStore(context).put("ai.$service", key?.trim()?.takeIf { it.isNotEmpty() })
    }

    fun aiProvider(context: Context, service: String): Provider? = aiKey(context, service)?.let { key ->
        when (service) {
            "Groq" -> Presets.groq(key)
            "Gemini" -> Presets.gemini(key)
            else -> Presets.openRouter(key)
        }
    }

    /** The models Nova tries for [service] (several for Gemini, whose free models are often busy). */
    fun aiProvidersFor(context: Context, service: String): List<Provider> {
        val key = aiKey(context, service) ?: return emptyList()
        return if (service == "Gemini") Presets.geminiModels(key) else listOfNotNull(aiProvider(context, service))
    }

    /** Every AI service that has a key, in the order Nova tries them. */
    fun aiProviders(context: Context): List<Provider> = AI_SERVICES.flatMap { aiProvidersFor(context, it) }

    private const val FULL_GREETING = "full_greeting"
    private const val WAKE_WORD = "wake_word"
    private const val HEADSET_WAKE = "headset_wake"
    private const val VOICE = "voice"
    private const val VOICE_STYLE = "voice_style"
    private const val ANNOUNCE_MESSAGES = "announce_messages"
    private const val ANNOUNCE_CALLS = "announce_calls"
    private const val ANSWER_BY_VOICE = "answer_calls_by_voice"
    private const val RIDE_BRIEFING = "ride_briefing"
    private const val LAST_BRIEFING_AT = "last_briefing_at"
    private const val HEADS_UPS = "heads_ups"
    private const val RIDE_RECORDER = "ride_recorder"
    private const val ON_SCREEN = "on_screen"
    private const val NOVA_ON = "nova_on"
    private const val BUSY_REPLY = "busy_reply"
    private const val LIVE_VOICE = "live_voice"
    private const val LIVE_VOICE_NAME = "live_voice_name"
    // New name, so everyone starts with the new default (off): "Hey Nova" must work without Bluetooth too.
    private const val SLEEP_WITHOUT_HEADSET = "sleep_without_headset_v2"

    /** Whether Nova mode listens for "Hey Nova" through the phone's mic. */
    fun wakeWord(context: Context): Boolean = prefs(context).getBoolean(WAKE_WORD, true)

    fun setWakeWord(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(WAKE_WORD, on).apply()
    }

    /**
     * Whether "Hey Nova" is heard through a connected Bluetooth headset's mic (helmet, earbuds)
     * instead of the phone's. This keeps the headset's call audio open, so music sounds like a call.
     */
    fun headsetWake(context: Context): Boolean = prefs(context).getBoolean(HEADSET_WAKE, true)

    fun setHeadsetWake(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(HEADSET_WAKE, on).apply()
    }

    /** Whether Nova stops listening for "Hey Nova" while no headset is connected, and wakes when one connects. */
    fun sleepWithoutHeadset(context: Context): Boolean = prefs(context).getBoolean(SLEEP_WITHOUT_HEADSET, false)

    fun setSleepWithoutHeadset(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(SLEEP_WITHOUT_HEADSET, on).apply()
    }

    /** The voice chosen in Settings (a Google voice name), or null for the best one. */
    fun voiceName(context: Context): String? = prefs(context).getString(VOICE, null)

    fun setVoiceName(context: Context, name: String) {
        prefs(context).edit().putString(VOICE, name).apply()
    }

    /**
     * What Nova remembers about [device]'s mic, for deciding which mic hears "Hey Nova" (see
     * WakeMicPolicy in the brain, which explains the rules and the failures behind them). Null if it was
     * never measured. Older records are ignored (they locked the R-01 helmet out twice), except that a
     * full-quality result from the 27 Nov build still counts.
     */
    fun micRecord(context: Context, device: String): MicRecord? {
        val p = prefs(context)
        val saved = p.getString("$MIC_RECORD:$device", null)
            ?: return if (p.getBoolean("$FULL_QUALITY_MIC:$device", false)) MicRecord(everFullQuality = true) else null
        val parts = saved.split('|')
        return runCatching { MicRecord(parts[0] == "1", parts[1].toInt(), parts[2].toLong()) }.getOrNull()
    }

    fun saveMicRecord(context: Context, device: String, record: MicRecord) {
        prefs(context).edit()
            .putString("$MIC_RECORD:$device", "${if (record.everFullQuality) 1 else 0}|${record.narrowbandConnections}|${record.lastMeasuredMs}")
            .remove(OLD_NARROWBAND_MICS)
            .remove("$OLD_NARROWBAND_STRIKES:$device")
            .remove("$OLD_NARROWBAND_STRIKES_V2:$device")
            .remove("$FULL_QUALITY_MIC:$device")
            .apply()
    }

    /** Keep listening for "Hey Nova" through the headset while music plays (the music then sounds like a phone call). */
    fun keepHeadsetDuringMusic(context: Context): Boolean = prefs(context).getBoolean(KEEP_HEADSET_DURING_MUSIC, false)

    fun setKeepHeadsetDuringMusic(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEEP_HEADSET_DURING_MUSIC, on).apply()
    }

    private const val MIC_RECORD = "mic_record_v3"
    private const val OLD_NARROWBAND_MICS = "narrowband_mics"
    private const val OLD_NARROWBAND_STRIKES = "narrowband_mic_strikes"
    private const val OLD_NARROWBAND_STRIKES_V2 = "narrowband_mic_strikes_v2"
    private const val FULL_QUALITY_MIC = "full_quality_mic"
    private const val KEEP_HEADSET_DURING_MUSIC = "keep_headset_during_music"

    /** Test: talk through Gemini Live (voice in, voice out) instead of the recognizer + AI + voice engine. */
    fun liveVoice(context: Context): Boolean = prefs(context).getBoolean(LIVE_VOICE, true) // on: used whenever there's a Gemini key

    fun setLiveVoice(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(LIVE_VOICE, on).apply()
    }

    fun liveVoiceName(context: Context): String = prefs(context).getString(LIVE_VOICE_NAME, null) ?: LiveSession.VOICES.first()

    fun setLiveVoiceName(context: Context, name: String) {
        prefs(context).edit().putString(LIVE_VOICE_NAME, name).apply()
    }

    /** Your wording for the "I'm riding" reply ({name} = your name), or null for the default. */
    fun busyReplyTemplate(context: Context): String? = prefs(context).getString(BUSY_REPLY, null)

    fun setBusyReplyTemplate(context: Context, text: String?) {
        prefs(context).edit().putString(BUSY_REPLY, text?.trim()?.takeIf { it.isNotEmpty() }).apply()
    }

    /** Whether you left Nova on, so she starts again after the phone restarts or the app updates. */
    fun novaOn(context: Context): Boolean = prefs(context).getBoolean(NOVA_ON, false)

    fun setNovaOn(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(NOVA_ON, on).apply()
    }

    /** Whether Nova tells you about new messages while a headset is connected. */
    fun announceMessages(context: Context): Boolean = prefs(context).getBoolean(ANNOUNCE_MESSAGES, true)

    fun setAnnounceMessages(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(ANNOUNCE_MESSAGES, on).apply()
    }

    /** Whether Nova tells you by herself while you ride when rain is about to start or the battery is low. */
    fun headsUps(context: Context): Boolean = prefs(context).getBoolean(HEADS_UPS, true)

    fun setHeadsUps(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(HEADS_UPS, on).apply()
    }

    /** Whether Nova records how the phone moves while a headset is connected (see RideRecorder). */
    fun rideRecorder(context: Context): Boolean = prefs(context).getBoolean(RIDE_RECORDER, true)

    fun setRideRecorder(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(RIDE_RECORDER, on).apply()
    }

    /**
     * Whether Nova's supernova appears at the bottom of the screen while you talk to her with the phone
     * unlocked, like Siri (needs Android's "Appear on top" permission too).
     */
    fun onScreen(context: Context): Boolean = prefs(context).getBoolean(ON_SCREEN, true)

    fun setOnScreen(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(ON_SCREEN, on).apply()
    }

    /** When the last ride briefing began (epoch ms), so it comes at most every 2 hours, also across restarts. */
    fun lastBriefingAt(context: Context): Long = prefs(context).getLong(LAST_BRIEFING_AT, 0L)

    fun setLastBriefingAt(context: Context, at: Long) {
        prefs(context).edit().putLong(LAST_BRIEFING_AT, at).apply()
    }

    /** Whether Nova gives a short ride briefing (weather, missed calls, messages) when your headset connects. */
    fun rideBriefing(context: Context): Boolean = prefs(context).getBoolean(RIDE_BRIEFING, true)

    fun setRideBriefing(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(RIDE_BRIEFING, on).apply()
    }

    /** Whether Nova says who's calling, and offers to call back after a missed call, while a headset is connected. */
    fun announceCalls(context: Context): Boolean = prefs(context).getBoolean(ANNOUNCE_CALLS, true)

    fun setAnnounceCalls(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(ANNOUNCE_CALLS, on).apply()
    }

    /** Whether, after saying who's calling, Nova asks "Should I answer?" and takes or declines the call on yes or no. */
    fun answerCallsByVoice(context: Context): Boolean = prefs(context).getBoolean(ANSWER_BY_VOICE, true)

    fun setAnswerCallsByVoice(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(ANSWER_BY_VOICE, on).apply()
    }

    /** "Natural", "Bright" or "Cute": see NovaVoice.styles. Bright by default. */
    fun voiceStyle(context: Context): String = prefs(context).getString(VOICE_STYLE, null) ?: "Bright"

    fun setVoiceStyle(context: Context, style: String) {
        prefs(context).edit().putString(VOICE_STYLE, style).apply()
    }

    /** When false, Nova greets fully once every 3 hours; the rest of the time she just beeps or says a quick "Yeah?". */
    fun fullGreeting(context: Context): Boolean = prefs(context).getBoolean(FULL_GREETING, false)

    fun setFullGreeting(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(FULL_GREETING, on).apply()
    }

    private fun prefs(context: Context) = context.getSharedPreferences("lab_settings", Context.MODE_PRIVATE)
}

/** Remembers on the phone which SIM you use for each contact, so Nova only asks the first time. */
class PhoneSimMemory(context: Context) : SimMemory {
    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    override fun simFor(contact: String): Int? = prefs.getInt(key(contact), 0).takeIf { it > 0 }

    override fun remember(contact: String, sim: Int) {
        prefs.edit().putInt(key(contact), sim).apply()
    }

    private fun key(contact: String) = contact.trim().lowercase()

    companion object {
        private const val FILE = "sim_memory"

        fun forgetAll(context: Context) {
            context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().clear().apply()
        }
    }
}
