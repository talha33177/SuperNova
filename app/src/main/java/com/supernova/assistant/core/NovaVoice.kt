package com.supernova.assistant.core

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice

/**
 * Nova's voice. Google's speech engine sounds far more natural than most phone makers' own
 * engines (Samsung's included), so Nova uses it when it's installed, with the voice chosen in
 * Settings, or the most natural English female voice it has. Only voices stored on the phone
 * are used, so she sounds the same offline and answers without a network delay.
 */
object NovaVoice {
    const val GOOGLE_ENGINE = "com.google.android.tts"

    /** Google's most natural English female voices, best first. */
    private val favourites = listOf(
        "en-us-x-tpf-local", "en-us-x-sfg-local", "en-us-x-iog-local", "en-gb-x-gba-local", "en-in-x-ena-local",
    )

    /** Google's engine if the phone has it, otherwise null (Android's default engine). */
    fun engine(context: Context): String? =
        GOOGLE_ENGINE.takeIf { runCatching { context.packageManager.getPackageInfo(it, 0) }.isSuccess }

    /**
     * Google's female English voices, by the code in the voice's name ("en-us-x-tpf-local" → "tpf").
     * Android doesn't say which voices are female, so Nova keeps only the ones known to be.
     */
    private val femaleVoices = setOf(
        "us" to "tpf", "us" to "sfg", "us" to "iog", "us" to "iob", "us" to "tpc",
        "gb" to "gba", "gb" to "gbc", "gb" to "gbg",
        "in" to "ena", "in" to "ahp", "in" to "cxx",
        "au" to "afa", "au" to "afc",
    )

    private fun isFemale(voice: Voice): Boolean {
        val code = voice.name.substringAfter("-x-", "").substringBefore("-")
        return (voice.locale.country.lowercase() to code) in femaleVoices
    }

    /** Google's female English voices stored on the phone. */
    fun choices(tts: TextToSpeech): List<Voice> =
        runCatching { tts.voices.orEmpty() }.getOrDefault(emptySet())
            .filter {
                it.locale.language == "en" && !it.isNetworkConnectionRequired && "notInstalled" !in it.features && isFemale(it)
            }
            .sortedWith(compareBy({ it.name !in favourites }, { favourites.indexOf(it.name) }, { it.name }))

    /** Voice styles: how high Nova's voice is. A little higher sounds brighter and cuter. */
    val styles = listOf("Natural" to 1.0f, "Bright" to 1.12f, "Cute" to 1.25f)

    fun best(tts: TextToSpeech): Voice? = choices(tts).firstOrNull()

    /**
     * A Bangla voice for Bangla in messages (the English voice can't say Bangla script). Bangladeshi
     * first, voices stored on the phone before ones that need the internet. Null if none is installed.
     */
    fun bangla(tts: TextToSpeech): Voice? =
        runCatching { tts.voices.orEmpty() }.getOrDefault(emptySet())
            .filter { it.locale.language == "bn" && "notInstalled" !in it.features }
            .sortedWith(compareBy({ it.isNetworkConnectionRequired }, { it.locale.country != "BD" }, { it.name }))
            .firstOrNull()

    /** Gives [tts] the voice chosen in Settings, or the best one. */
    fun apply(context: Context, tts: TextToSpeech) {
        val voices = choices(tts)
        val voice = voices.firstOrNull { it.name == NovaSettings.voiceName(context) } ?: voices.firstOrNull()
        voice?.let { tts.voice = it }
        val style = styles.firstOrNull { it.first == NovaSettings.voiceStyle(context) } ?: styles[1]
        tts.setPitch(style.second)
        tts.setSpeechRate(1.08f) // a touch quicker sounds livelier and gets answers out sooner
        EventLog.add("VOICE", "Voice: ${voice?.name ?: "the phone's default"}, ${style.first.lowercase()}")
    }

    /** "US English, voice TPF" */
    fun label(voice: Voice): String {
        val region = when (voice.locale.country) {
            "US" -> "US"
            "GB" -> "British"
            "IN" -> "Indian"
            "AU" -> "Australian"
            "NG" -> "Nigerian"
            else -> voice.locale.displayCountry
        }
        val code = voice.name.substringAfter("-x-", voice.name).substringBefore("-").uppercase()
        return "$region English, voice $code"
    }

    /** One of the most natural-sounding voices (Settings says so under its name). */
    fun natural(voice: Voice): Boolean = voice.name in favourites

    const val SAMPLE = "Hi! SuperNova is here."
}
