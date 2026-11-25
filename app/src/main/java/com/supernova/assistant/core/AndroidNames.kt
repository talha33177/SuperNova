package com.supernova.assistant.core

import android.media.AudioDeviceInfo
import android.media.session.PlaybackState
import android.speech.SpeechRecognizer

/** Readable names for Android's numeric codes, used in the lab log. */
fun audioDeviceName(device: AudioDeviceInfo?): String {
    if (device == null) return "none"
    val kind = when (device.type) {
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth call audio"
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth music audio"
        AudioDeviceInfo.TYPE_BLE_HEADSET -> "Bluetooth LE headset"
        AudioDeviceInfo.TYPE_BLE_SPEAKER -> "Bluetooth LE speaker"
        AudioDeviceInfo.TYPE_BUILTIN_MIC -> "phone mic"
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "phone speaker"
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "phone earpiece"
        AudioDeviceInfo.TYPE_WIRED_HEADSET -> "wired headset"
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "wired headphones"
        AudioDeviceInfo.TYPE_USB_HEADSET -> "USB headset"
        AudioDeviceInfo.TYPE_TELEPHONY -> "phone call line"
        else -> "type ${device.type}"
    }
    return "${device.productName} ($kind)"
}

fun playbackStateName(state: Int?): String = when (state) {
    PlaybackState.STATE_PLAYING -> "playing"
    PlaybackState.STATE_PAUSED -> "paused"
    PlaybackState.STATE_STOPPED -> "stopped"
    PlaybackState.STATE_BUFFERING -> "buffering"
    PlaybackState.STATE_CONNECTING -> "connecting"
    PlaybackState.STATE_SKIPPING_TO_NEXT -> "skipping to next"
    PlaybackState.STATE_SKIPPING_TO_PREVIOUS -> "skipping to previous"
    PlaybackState.STATE_ERROR -> "error"
    PlaybackState.STATE_NONE, null -> "idle"
    else -> "state $state"
}

fun speechErrorName(error: Int): String = when (error) {
    SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "network timeout"
    SpeechRecognizer.ERROR_NETWORK -> "network error"
    SpeechRecognizer.ERROR_AUDIO -> "audio recording error"
    SpeechRecognizer.ERROR_SERVER -> "server error"
    SpeechRecognizer.ERROR_CLIENT -> "client error"
    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "no speech heard"
    SpeechRecognizer.ERROR_NO_MATCH -> "speech not recognised"
    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "recognizer busy"
    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "missing permission"
    SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> "too many requests"
    SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> "recognizer disconnected"
    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED -> "language not supported"
    SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> "language not downloaded"
    else -> "error $error"
}
