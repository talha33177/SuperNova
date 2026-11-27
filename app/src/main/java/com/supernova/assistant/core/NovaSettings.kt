package com.supernova.assistant.core

import android.content.Context
import com.supernova.brain.SimMemory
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
    private const val RIDE_BRIEFING = "ride_briefing"
    private const val NOVA_ON = "nova_on"
    private const val BUSY_REPLY = "busy_reply"
    private const val LIVE_VOICE = "live_voice"
    // New names: the old records flagged the R-01 helmet as phone-call quality for good, and are ignored now.
    private const val NARROWBAND_MICS = "narrowband_mic_strikes_v2"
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
     * Headsets whose mic only ever gives phone-call quality (twice in a row, on separate connections, and
     * never full quality), like the HOCO EQ34 earbuds: "Hey Nova" uses the phone mic with them.
     *
     * A headset that has given full quality even once is never put here. The R-01 helmet's link comes back
     * in phone-call quality after a call or a conversation now and then (25 and 27 Nov 2026), and putting it
     * here kept "Hey Nova" on the pocketed phone mic, which can't hear you in a helmet. Nova never measured
     * the helmet again, so it never recovered by itself.
     */
    fun isNarrowbandMic(context: Context, device: String): Boolean =
        !hadFullQualityMic(context, device) && narrowbandStrikes(context, device) >= NARROWBAND_STRIKES

    /** True if [device]'s mic has given full quality at least once: it can, so a phone-call-quality link is a bad link. */
    fun hadFullQualityMic(context: Context, device: String): Boolean = prefs(context).getBoolean("$FULL_QUALITY_MIC:$device", false)

    /** Records one measurement of [device]'s mic. Full quality clears its record and marks it as able to. */
    fun noteMicQuality(context: Context, device: String, narrowband: Boolean): Int {
        val strikes = if (narrowband) narrowbandStrikes(context, device) + 1 else 0
        prefs(context).edit()
            .putInt("$NARROWBAND_MICS:$device", strikes)
            .apply { if (!narrowband) putBoolean("$FULL_QUALITY_MIC:$device", true) }
            .remove(OLD_NARROWBAND_MICS)
            .remove("$OLD_NARROWBAND_STRIKES:$device")
            .apply()
        return strikes
    }

    private fun narrowbandStrikes(context: Context, device: String): Int =
        prefs(context).getInt("$NARROWBAND_MICS:$device", 0)

    private const val OLD_NARROWBAND_MICS = "narrowband_mics"
    private const val OLD_NARROWBAND_STRIKES = "narrowband_mic_strikes" // locked the R-01 on 27 Nov: everyone starts afresh
    private const val FULL_QUALITY_MIC = "full_quality_mic"
    private const val NARROWBAND_STRIKES = 2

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
