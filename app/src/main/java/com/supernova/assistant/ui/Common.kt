package com.supernova.assistant.ui

import com.supernova.assistant.core.NovaService

/** What the screens show about setup and settings, read fresh whenever the app comes to the front. */
data class SetupStatus(
    val missingPermissions: List<String>,
    val notificationAccess: Boolean,
    val batteryUnrestricted: Boolean,
    val redialCatcher: Boolean,
    val fullGreeting: Boolean,
    val wakeWord: Boolean,
    val headsetWake: Boolean,
    val keepHeadsetDuringMusic: Boolean,
    val sleepWithoutHeadset: Boolean,
    /** The Bluetooth headsets connected now, by name ("R-01"). */
    val headsets: List<String>,
    /** Voices Nova can use, and the one she uses now. */
    val voices: List<VoiceChoice>,
    val voiceName: String?,
    val announceMessages: Boolean,
    val announceCalls: Boolean,
    val rideBriefing: Boolean,
    val headsUps: Boolean,
    val rideRecorder: Boolean,
    /** Nova's supernova floats at the bottom of the screen while you talk to her with the phone unlocked. */
    val onScreen: Boolean,
    /** Your busy-message wording ({name} = your name), and how it reads now. */
    val busyReplyTemplate: String,
    val busyReplyPreview: String,
    val liveVoice: Boolean,
    val liveVoiceName: String,
    /** What Nova remembers about you, oldest first. */
    val memoryFacts: List<String>,
    /** Nova's diary, newest first ("Fri 27 Nov: …"). */
    val diary: List<String>,
    /** Android lets Nova display over other apps: to open Google Maps from the background, and to float on screen. */
    val overOtherApps: Boolean,
    /** Your emergency contacts' names, in the order Nova alerts them. */
    val emergencyContacts: List<String>,
    val voiceStyle: String,
    /** AI service ("Groq", "Gemini", "OpenRouter") to whether a key is saved for it. */
    val aiKeys: Map<String, Boolean>,
    /** "Should I answer?" after saying who's calling, and whether Android lets Nova take or decline phone calls. */
    val answerCallsByVoice: Boolean = true,
    val canAnswerCalls: Boolean = true,
) {
    /** The things Nova can't work properly without. */
    val essentialsDone: Boolean get() = missingPermissions.isEmpty() && notificationAccess && batteryUnrestricted
}

/** A phone voice: its Google name, how Settings shows it, and whether it's one of the most natural ones. */
data class VoiceChoice(val name: String, val label: String, val natural: Boolean = false)

/** What the screens can ask the app to do. */
class NovaActions(
    val requestPermissions: () -> Unit,
    val openNotificationAccess: () -> Unit,
    val openBatterySettings: () -> Unit,
    val startNova: () -> Unit,
    val stopNova: () -> Unit,
    val talk: () -> Unit,
    val allowRedialCatcher: () -> Unit,
    val setWakeWord: (Boolean) -> Unit,
    val setHeadsetWake: (Boolean) -> Unit,
    val setKeepHeadsetDuringMusic: (Boolean) -> Unit,
    val setSleepWithoutHeadset: (Boolean) -> Unit,
    /** Picks Nova's voice and plays a sample of it. */
    val chooseVoice: (String) -> Unit,
    /** Picks the voice style ("Natural", "Bright", "Cute") and plays a sample. */
    val chooseVoiceStyle: (String) -> Unit,
    val setAnnounceMessages: (Boolean) -> Unit,
    val setAnnounceCalls: (Boolean) -> Unit,
    val setRideBriefing: (Boolean) -> Unit,
    val setHeadsUps: (Boolean) -> Unit,
    val setRideRecorder: (Boolean) -> Unit,
    val setOnScreen: (Boolean) -> Unit,
    /** Saves your busy-message wording; null puts back the default. */
    val saveBusyReply: (String?) -> Unit,
    val setLiveVoice: (Boolean) -> Unit,
    val chooseLiveVoice: (String) -> Unit,
    val forgetFact: (String) -> Unit,
    val forgetAllFacts: () -> Unit,
    val clearDiary: () -> Unit,
    /** Sends what you typed in the chat to Nova. */
    val sendChat: (String) -> Unit,
    /** Deletes the saved conversation (what Nova remembers of earlier conversations). */
    val clearChat: () -> Unit,
    val allowOverOtherApps: () -> Unit,
    val removeEmergencyContact: (String) -> Unit,
    /** Opens Google's screen for downloading more voices. */
    val getMoreVoices: () -> Unit,
    val setFullGreeting: (Boolean) -> Unit,
    val forgetSims: () -> Unit,
    val saveAiKey: (service: String, key: String?) -> Unit,
    val testAi: (service: String, onResult: (String) -> Unit) -> Unit,
    val runTest: (NovaService.Test, String?) -> Unit,
    val musicPrevious: () -> Unit,
    val musicPlayPause: () -> Unit,
    val musicNext: () -> Unit,
    val setAnswerCallsByVoice: (Boolean) -> Unit = {},
    /** Shares Nova's event log as a file, through the app you pick (WhatsApp, email…). */
    val sendReport: () -> Unit = {},
)

