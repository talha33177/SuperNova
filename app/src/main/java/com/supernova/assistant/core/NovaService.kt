package com.supernova.assistant.core

import android.Manifest
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.ToneGenerator
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.telecom.TelecomManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.view.KeyEvent
import androidx.core.content.IntentCompat
import com.supernova.assistant.MainActivity
import com.supernova.assistant.R
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import android.media.MediaMetadata
import android.os.BatteryManager
import com.supernova.brain.Assistant
import com.supernova.brain.BanglaText
import com.supernova.brain.LiveHeard
import com.supernova.brain.SendConfirmation
import com.supernova.brain.ai.ChatMessage
import com.supernova.brain.ai.LlmBrain
import kotlinx.coroutines.awaitAll
import com.supernova.brain.ai.ProviderPool
import com.supernova.brain.Command
import com.supernova.brain.Contact
import com.supernova.brain.MediaAction
import com.supernova.brain.Nova
import com.supernova.brain.NovaReply
import com.supernova.brain.Sims
import com.supernova.brain.Facts
import com.supernova.brain.Briefing
import com.supernova.brain.BriefingInfo
import com.supernova.brain.Diary
import com.supernova.brain.DiaryEntry
import com.supernova.brain.Agenda
import com.supernova.brain.HeadsUp
import com.supernova.brain.Recall
import com.supernova.brain.Situation
import com.supernova.brain.audio.LinkAction
import com.supernova.brain.audio.WakeMic
import com.supernova.brain.audio.WakeMicPolicy
import com.supernova.brain.audio.WakeSituation
import com.supernova.brain.CallWords
import com.supernova.brain.Caller
import com.supernova.brain.MissedCall
import com.supernova.brain.CallReplies
import com.supernova.brain.CallReply
import com.supernova.brain.search.WebSearch
import java.time.LocalDate
import java.time.LocalDateTime
import com.supernova.brain.ReminderTime
import com.supernova.brain.weather.WeatherClient
import com.supernova.brain.traffic.BadTrafficKey
import com.supernova.brain.traffic.TrafficClient
import com.supernova.brain.traffic.TrafficWords
import com.supernova.brain.weather.WeatherWords
import android.telecom.PhoneAccountHandle
import android.telephony.SubscriptionManager
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.LocalTime
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.random.Random

/**
 * Nova mode: a foreground service with microphone access, so Nova keeps working after you lock
 * the phone. It listens for "Hey Nova", catches the headset's redial button, runs conversations,
 * and carries out calls and music commands. It also runs the diagnostics tests.
 */
class NovaService : Service() {

    enum class Test(val label: String, val countdown: Boolean = true) {
        RECORD("Mic recording"),
        MIC_LINK("Mic link for 30 seconds"),
        SPEECH("Speech recognizer"),
        VOICE_MEDIA("Voice through the music audio"),
        VOICE_CALL("Voice through the call audio"),
        CALL("Phone call"),
        TAKE_BUTTONS("Send button presses to this app", countdown = false),

        /** For a minute, each "Hey Nova" is counted (with a beep) instead of answered: say it 10 times. */
        WAKE_COUNT("\"Hey Nova\" test", countdown = false),

        /** The same with the phone's mic plain (no call processing), to compare the two in the same place. */
        WAKE_COUNT_PLAIN("\"Hey Nova\" test, plain mic", countdown = false),
    }

    companion object {
        private const val ACTION_START = "com.supernova.assistant.action.START"
        private const val ACTION_STOP = "com.supernova.assistant.action.STOP"
        private const val ACTION_TEST = "com.supernova.assistant.action.TEST"
        private const val ACTION_TALK = "com.supernova.assistant.action.TALK"
        private const val ACTION_TYPE = "com.supernova.assistant.action.TYPE"
        private const val EXTRA_TEXT = "text"
        private const val NEW_CONVERSATION_MS = 5 * 60_000L // typing after this long starts a new conversation
        private const val EXTRA_TEST = "test"
        private const val EXTRA_NUMBER = "number"
        private const val EXTRA_KEEP_ON = "keep_on"
        private const val EXTRA_AFTER_RESTART = "after_restart"
        private const val CHANNEL_ID = "ride_mode"
        private const val NOTIFICATION_ID = 1
        private const val COUNTDOWN_MS = 10_000L
        private const val WAKE_COUNT_MS = 60_000L // the "Hey Nova" test lasts a minute…
        private const val WAKE_COUNT_TRIES = 10 // …or until it has heard this many
        private const val MAX_ROUNDS = 6
        private const val WAKE_CHECK_MS = 30_000L // how often Nova checks that "Hey Nova" really listens
        private const val RIDE_WATCH_MS = 5 * 60_000L // heads-ups: the battery is checked this often
        private const val WEATHER_CHECK_MS = 20 * 60_000L // and the weather this often
        private const val BRIEFING_EVERY_MS = 2 * 60 * 60_000L // a ride briefing at most every 2 hours
        private const val READ_AT_ONCE = 5 // messages read in one go; Nova offers to read on
        private const val MAX_MESSAGE_CHARS = 300 // long forwarded forms and offers are cut short
        private const val BANGLISH_TO_BANGLA =
            "The user's message is Bangla written in English letters (Banglish), maybe mixed with English words. " +
                "Rewrite it in Bangla script so a Bangla text-to-speech voice can read it aloud. Keep the meaning and " +
                "words exactly; leave English words, names and numbers as they are. Reply with only the rewritten message."
        private const val FULL_GREETING_EVERY_MS = 3 * 60 * 60_000L
        private const val SPEECH_TAIL_MS = 250L // wait for her last word to finish in the headset before listening
        private const val EARLY_FINISH_MS = 650L // a pause this long after a complete command ends listening
        // Instant commands answer in well under this; anything slower (the AI, weather, traffic) gets a
        // natural "Hmm, let me see…" while the answer is on its way.
        private const val PATIENCE_MS = 600L
        private const val MAPS = "com.google.android.apps.maps"
        private const val NO_WEATHER = "The weather service didn't answer. Try again in a minute."

        private val _running = MutableStateFlow(false)
        val running: StateFlow<Boolean> = _running.asStateFlow()

        /** True while Nova's own app is on screen: its home screen shows her supernova already. */
        private val appOnScreen = MutableStateFlow(false)

        fun setAppOnScreen(on: Boolean) {
            appOnScreen.value = on
        }

        private val _talking = MutableStateFlow(false)

        /** True while Nova is in a conversation: greeting, listening or answering. */
        val talking: StateFlow<Boolean> = _talking.asStateFlow()

        /** The conversation so far (saved on the phone), oldest first, for the home and chat screens. */
        val chat: StateFlow<List<ChatLine>> = ChatHistory.lines

        private val _thinking = MutableStateFlow(false)

        /** True while Nova works out her answer to something you typed. */
        val thinking: StateFlow<Boolean> = _thinking.asStateFlow()

        private fun addChat(fromNova: Boolean, text: String, via: String? = null, typed: Boolean = false, note: Boolean = false, fromInbox: Boolean = false) {
            ChatHistory.add(ChatLine(fromNova, text.trim(), via = via, typed = typed, note = note, fromInbox = fromInbox))
        }

        /**
         * Something you typed in the chat. Nova answers in writing (she doesn't speak) and does what you
         * asked, also with Nova mode off: then Android runs her just for this message.
         */
        fun type(context: Context, text: String) {
            if (text.isBlank()) return
            val service = instance
            if (service != null) {
                service.mainHandler.post { service.typed(text) }
            } else {
                context.startService(Intent(context, NovaService::class.java).setAction(ACTION_TYPE).putExtra(EXTRA_TEXT, text))
            }
        }

        fun start(context: Context, afterRestart: Boolean = false) {
            context.startForegroundService(
                Intent(context, NovaService::class.java).setAction(ACTION_START).putExtra(EXTRA_AFTER_RESTART, afterRestart),
            )
        }

        fun stop(context: Context, keepOn: Boolean = false) {
            context.startService(Intent(context, NovaService::class.java).setAction(ACTION_STOP).putExtra(EXTRA_KEEP_ON, keepOn))
        }

        /** Starts Nova mode if needed, then a conversation (the on-screen and notification buttons). */
        fun talk(context: Context) {
            context.startForegroundService(Intent(context, NovaService::class.java).setAction(ACTION_TALK))
        }

        fun runTest(context: Context, test: Test, number: String? = null) {
            context.startService(
                Intent(context, NovaService::class.java)
                    .setAction(ACTION_TEST)
                    .putExtra(EXTRA_TEST, test.name)
                    .putExtra(EXTRA_NUMBER, number),
            )
        }

        /** The running service, so the redial catcher can ask Nova to speak. */
        @Volatile
        private var instance: NovaService? = null

        /** A headset redial was caught: Nova greets you instead of the call going out. */
        fun wake() {
            val service = instance ?: return
            service.mainHandler.post { service.greet() }
        }

        /** The "Hey Nova" setting changed: start or stop listening to match it. */
        fun refreshWakeWord() {
            val service = instance ?: return
            service.mainHandler.post { service.updateWakeListening() }
        }

        /** The AI keys changed in Settings: give Nova a brain that uses the new ones. */
        fun refreshAi() {
            val service = instance ?: return
            service.mainHandler.post { service.rebuildAssistant() }
        }

        /** Nova is running but Android gave her no microphone (see onMicBlocked). */
        @Volatile
        var micBlocked = false
            private set

        /** A reminder or timer went off: with a headset connected, Nova says it. */
        fun remind(text: String) {
            val service = instance ?: return
            service.mainHandler.post { service.sayReminder(text) }
        }

        /** A new voice was chosen in Settings. */
        fun refreshVoice() {
            val service = instance ?: return
            service.mainHandler.post {
                if (!_running.value) return@post
                if (NovaVoice.engine(service) != service.ttsEngine) {
                    service.startVoice() // a different voice engine was chosen
                } else {
                    val engine = service.tts
                    if (engine != null && service.ttsReady) NovaVoice.apply(service, engine)
                }
            }
        }

        /** Called while the app is on screen: if location was just allowed, Nova mode starts using it. */
        fun refreshForeground() {
            val service = instance ?: return
            service.mainHandler.post { service.updateForegroundTypes() }
        }

        /** "Record ride motion" was switched on or off in Settings. */
        fun refreshRideRecorder() {
            val service = instance ?: return
            service.mainHandler.post { service.updateRideRecorder() }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var helmet: HeadsetAudio
    private lateinit var audioManager: AudioManager
    private var mediaSession: MediaSession? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var ttsStarted = CompletableDeferred<Unit>()
    private var telephonyCallback: TelephonyCallback? = null
    private var testJob: Job? = null
    private var contacts: List<Contact> = emptyList()
    private var brain: LlmBrain? = null
    private var diaryBrain: LlmBrain? = null
    private var diaryJob: Job? = null
    private lateinit var assistant: Assistant
    private var lastFullGreetingAt = 0L
    private var wakeListener: WakeWordListener? = null
    private val weather by lazy { WeatherClient() }
    private var foregroundTypes = 0
    private var wakeJob: Job? = null
    private var asleep: Boolean? = null // null until first decided (just turned on)
    private var readyJob: Job? = null
    private var ttsEngine: String? = null
    private var checkMicAfterRestart = false
    private var heardSpeech = false // the recognizer heard you speak during the last listen
    private var askedToReply = false // Nova just read a message and asked "Want to reply?"
    private var lastAnnounced: String? = null
    private var lastAnnouncedAt = 0L
    private var wakeOnHeadset = false // listening for "Hey Nova" through the headset, with its mic link open
    @Volatile private var banglaVoice: android.speech.tts.Voice? = null // for Bangla in messages
    private val narrowbandNow = mutableSetOf<String>() // headsets whose mic link came up in phone-call quality this connection
    private val reopensThisConnection = mutableMapOf<String, Int>() // bad links reopened, per headset (see onMicMeasured)
    private var lastWakeWhy: String? = null // why "Hey Nova" uses the mic it does, logged when it changes
    private var reopenUntil = 0L // a link is being reopened until then (elapsedRealtime): the check leaves it alone
    private var lastWakeRepairAt = 0L // the check fixes a dead mic at most once a minute
    private var wakeStatus: String? = null // shown in the notification: which mic "Hey Nova" uses

    /** The chat Nova just announced ("Message from Marium. Shall I read it?"): a yes reads all of that chat's messages. */
    private var announcedChat: String? = null

    /** When the current conversation began (epoch ms): everything before it is "earlier" for the AI. */
    @Volatile private var conversationStartedAt = 0L
    private var lastTypedAt = 0L
    private var typingJobs = 0 // typed messages Nova is still answering

    /** Nova is about to say other people's messages: that line is shown in the chat but not given to the AI later. */
    @Volatile private var readingMessagesAloud = false
    private fun takeInboxFlag() = readingMessagesAloud.also { readingMessagesAloud = false }

    /**
     * A message, reply or busy message Gemini Live wants to send, waiting for your yes. [draftedAt]:
     * elapsedRealtime. [sms]: the busy message by SMS to someone whose call you missed, exactly as read out.
     */
    private class LiveDraft(val command: Command, val target: InMessage?, val draftedAt: Long, val sms: Command.SendText? = null)
    private var liveDraft: LiveDraft? = null
    private var callState = TelephonyManager.CALL_STATE_IDLE

    // Calls (see CallWatch): who's calling, missed calls, "call them back".
    private var stopCallListening: (() -> Unit)? = null
    private var ringingSince = 0L // epoch ms the phone started ringing; 0 when it isn't
    private var answeredThisCall = false
    private var ringAnnounced = false
    private var phoneRingingName: String? = null // from the phone app's call notification

    /** The call you missed last, and when Nova last told you about calls (elapsedRealtime), for "call back" and the busy message. */
    private var lastMissed: MissedCall? = null
    private var callContextAt = 0L

    /** When Nova last told you about or read a message (elapsedRealtime): then the busy message goes to that message. */
    private var messageContextAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        helmet = HeadsetAudio(this)
        audioManager = getSystemService(AudioManager::class.java)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Nova mode", NotificationManager.IMPORTANCE_LOW),
        )
        rebuildAssistant()
    }

    /** (Re)creates Nova's brain with the AI keys saved in Settings (none: built-in commands only). */
    private fun rebuildAssistant() {
        val providers = NovaSettings.aiProviders(this)
        brain = providers.takeIf { it.isNotEmpty() }?.let { LlmBrain(ProviderPool(it)) }
        // Its own copy for writing the diary in the background, so it never gets in a conversation's way.
        diaryBrain = providers.takeIf { it.isNotEmpty() }?.let { LlmBrain(ProviderPool(it)) }
        assistant = Assistant(
            contacts = { contacts }, ai = brain, sims = ::phoneSims, simMemory = PhoneSimMemory(this), memory = PhoneMemory(this),
            busyText = { note -> com.supernova.brain.BusyMessage.text(NovaSettings.busyReplyTemplate(this), yourName(), note) },
            replyTarget = { MessageInbox.current?.sender },
            earlierConversation = ::earlierForAi,
            diary = { Diary.forPrompt(DiaryStore.entries(), java.time.LocalDate.now()) },
            onTheGo = { helmet.connectedHeadsets().isNotEmpty() }, // with a headset: short answers; at the phone: a little more
            missedCall = ::recentMissedCall,
            busyCaller = ::busyCaller,
            busyCallText = { note -> com.supernova.brain.BusyMessage.forCall(NovaSettings.busyReplyTemplate(this), yourName(), note) },
            usualSim = ::simFromHistory,
        )
        EventLog.add("AI", if (providers.isEmpty()) "No AI key saved, so built-in commands only" else "AI: ${providers.joinToString(", then ")}")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                // Only after a restart can Android start Nova without the mic; a phone call also silences the mic.
                checkMicAfterRestart = intent.getBooleanExtra(EXTRA_AFTER_RESTART, false)
                startRideMode()
            }
            ACTION_TALK -> {
                startRideMode()
                if (_running.value) greet()
            }
            ACTION_TYPE -> intent.getStringExtra(EXTRA_TEXT)?.let { typed(it) } ?: stopIfIdle()
            ACTION_STOP -> {
                if (!intent.getBooleanExtra(EXTRA_KEEP_ON, false)) NovaSettings.setNovaOn(this, false) // you turned her off
                stopRideMode()
            }
            ACTION_TEST -> {
                val name = intent.getStringExtra(EXTRA_TEST)
                val test = Test.entries.firstOrNull { it.name == name }
                if (!_running.value) {
                    EventLog.add("TEST", "Start Nova mode first")
                    stopSelf()
                } else if (test != null) {
                    runTest(test, intent.getStringExtra(EXTRA_NUMBER))
                }
            }
        }
        return START_NOT_STICKY
    }

    /**
     * Something you typed in the chat (see [type]): Nova answers in writing, with the same brain and
     * memory as when you talk to her, and does what you asked (a reminder, a call, music).
     */
    private fun typed(text: String) {
        val words = text.trim()
        if (words.isEmpty()) return stopIfIdle()
        val now = System.currentTimeMillis()
        if (now - lastTypedAt > NEW_CONVERSATION_MS && testJob?.isActive != true) conversationStartedAt = now
        lastTypedAt = now
        addChat(fromNova = false, words, typed = true)
        typingJobs++
        _thinking.value = true
        scope.launch {
            val toCarryOut = mutableListOf<Command>()
            try {
                // With Nova mode off, the contacts aren't loaded yet ("call Ammu").
                if (contacts.isEmpty()) contacts = withContext(Dispatchers.IO) { PhoneContacts.load(this@NovaService) }
                val before = assistant.memory.facts()
                val reply = assistant.handle(words, typed = true) // a written answer, a little longer when it helps
                val answer = answerFor(reply, toCarryOut)
                brain?.takeProblems()?.forEach { EventLog.add("AI", it) }
                val answeredBy = brain?.takeAnsweredBy()
                answeredBy?.let { EventLog.add("AI", "Answered by $it (typed)") }
                addChat(fromNova = true, answer.ifBlank { "Done." }, via = answeredBy?.name, typed = true, fromInbox = takeInboxFlag())
                noteMemoryChanges(before)
                askedToReply = false // only a spoken conversation keeps listening for an answer
                writeDiary()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                EventLog.add("CHAT", "Couldn't answer: ${e.message}")
                addChat(fromNova = true, "Sorry, something went wrong. Try again?", typed = true)
            } finally {
                typingJobs--
                if (typingJobs == 0) _thinking.value = false
            }
            for (command in toCarryOut) {
                runCatching { carryOut(command) }.onFailure { EventLog.add("NOVA", "Couldn't do $command: ${it.message}") }
            }
            stopIfIdle()
        }
    }

    /** Android ran Nova just to answer a typed message: stop again once that's done (Nova mode stays off). */
    private fun stopIfIdle() {
        if (!_running.value && typingJobs == 0 && testJob?.isActive != true) stopSelf()
    }

    /** The end of your earlier conversations for the AI; older days the diary covers come as diary entries instead. */
    private fun earlierForAi(): List<String> = ChatHistory.forAi(
        before = conversationStartedAt.takeIf { it > 0 } ?: System.currentTimeMillis(),
        skipDays = Diary.coveredDays(DiaryStore.entries()),
    )

    /**
     * Writes the diary for finished days that had conversations: one AI request per day, in the background
     * and never during a conversation. A day that fails (no internet) is simply tried again next time.
     */
    private fun writeDiary() {
        val ai = diaryBrain ?: return
        if (diaryJob?.isActive == true) return
        diaryJob = scope.launch {
            delay(20_000) // after starting up or a conversation, not while you're talking
            val lines = withContext(Dispatchers.Default) { ChatHistory.pastLines() }
            val today = java.time.LocalDate.now()
            for (day in Diary.daysToWrite(lines, DiaryStore.entries(), today)) {
                if (testJob?.isActive == true) break // a conversation started: next time
                val text = Diary.dayText(lines.filter { it.at.toLocalDate() == day })
                val reply = withTimeoutOrNull(25_000) {
                    runCatching { ai.ask(listOf(ChatMessage("user", text)), Diary.WRITER_PROMPT, allowTools = false).speech }.getOrNull()
                }
                val entry = Diary.entryFrom(reply)
                if (entry == null) {
                    EventLog.add("DIARY", "Couldn't write the diary for $day yet (no answer from the AI)")
                    break
                }
                DiaryStore.put(DiaryEntry(day, entry))
                EventLog.add("DIARY", if (entry.isEmpty()) "Nothing worth keeping from $day" else "Diary for $day: $entry")
            }
        }
    }

    /** "What did I tell you about Karim?", "What did we talk about on Tuesday?": the diary and earlier conversations. */
    private fun recall(command: Command.Recall): String {
        val date = command.date?.let { runCatching { java.time.LocalDate.parse(it.trim()) }.getOrNull() }
        return Recall.search(DiaryStore.entries(), ChatHistory.pastLines(), command.query, date, java.time.LocalDate.now())
    }

    /** "What's on today?", "What's my next meeting?": from the phone's calendar (Samsung Calendar and the others). */
    private suspend fun calendar(command: Command.CheckCalendar): String {
        if (!PhoneCalendar.hasPermission(this)) return "I can't see your calendar yet. Open SuperNova and allow Calendar."
        val answer = withContext(Dispatchers.IO) {
            Agenda.answer(command.day, LocalDateTime.now()) { from, to -> PhoneCalendar.events(this@NovaService, from, to) }
        }
        EventLog.add("CALENDAR", "${command.day ?: "coming up"}: $answer")
        return answer
    }

    /** Shows in the chat what Nova just saved to or removed from her memory, so you can check it. */
    private fun noteMemoryChanges(before: List<String>) {
        val after = assistant.memory.facts()
        (after - before.toSet()).forEach { addChat(fromNova = true, "Remembered: $it", note = true) }
        (before - after.toSet()).forEach { addChat(fromNova = true, "Forgot: $it", note = true) }
    }

    override fun onDestroy() {
        if (_running.value) stopRideMode()
        instance = null
        scope.cancel()
        super.onDestroy()
    }

    // ---- Nova mode ----

    private fun startRideMode() {
        // Once running, keep the same types: Android may refuse new ones while the phone is locked.
        val types = if (_running.value && foregroundTypes != 0) foregroundTypes else wantedForegroundTypes()
        val mic = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        if (!goForeground(types) && (types == mic || !goForeground(mic))) {
            EventLog.add("NOVA", "Couldn't start Nova mode")
            if (!_running.value) stopSelf()
            return
        }
        if (_running.value) return
        _running.value = true
        EventLog.add("NOVA", "Nova mode on. You can lock the phone now.")
        NovaSettings.setNovaOn(this, true)
        micBlocked = false
        EventLog.add("AUDIO", "Headsets: " + helmet.connectedHeadsets().joinToString().ifEmpty { "none connected" })
        EventLog.add("AUDIO", "Mic link targets: " + helmet.micLinkTargets().joinToString().ifEmpty { "none" })
        // No media session here: since Nova plays her own voice (Gemini Live), Android sent the headset's
        // play button and Nova's own "play" key to her idle session instead of the music app (27 Nov 2026).
        // Only the "send button presses to this app" test makes one (takeMediaButtons).
        watchCalls()
        audioManager.registerAudioDeviceCallback(headsetWatcher, mainHandler)
        audioManager.registerAudioPlaybackCallback(musicWatcher, mainHandler)
        MediaWatch.start(applicationContext)
        MessageInbox.onNew = { message -> onNewMessage(message) }
        CallWatch.onEvent = { event -> onCallEvent(event) }
        CallWatch.onRingingNumber = { number -> onRingingNumber(number) }
        stopCallListening = CallWatch.listen(this)
        watchScreenForMark()
        scope.launch {
            contacts = withContext(Dispatchers.IO) { PhoneContacts.load(this@NovaService) }
            EventLog.add("NOVA", "Contacts loaded: ${contacts.size}")
            EventLog.add("CALL", "SIM cards: ${phoneSims()}")
        }
        startVoice()
        updateWakeListening()
        mainHandler.postDelayed(wakeCheck, WAKE_CHECK_MS)
        writeDiary() // any finished day not written yet
        lastWeatherCheckAt = System.currentTimeMillis() // the ride briefing has just covered the weather
        mainHandler.postDelayed(rideWatch, RIDE_WATCH_MS)
        updateRideRecorder()
    }

    private val rideRecorder by lazy { RideRecorder(applicationContext) }

    /** Records the ride's motion while Nova is on and a headset is connected (see RideRecorder). Never alerts. */
    private fun updateRideRecorder() {
        val riding = _running.value && NovaSettings.rideRecorder(this) && helmet.connectedHeadsets().isNotEmpty()
        if (riding) rideRecorder.start() else rideRecorder.stop()
    }

    /** Starts the voice engine chosen in Settings (Google's if none was chosen). */
    private fun startVoice() {
        tts?.shutdown()
        ttsReady = false
        ttsStarted = CompletableDeferred()
        val engine = NovaVoice.engine(this)
        ttsEngine = engine
        tts = TextToSpeech(this, { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            if (ttsReady) tts?.let {
                NovaVoice.apply(this, it)
                banglaVoice = NovaVoice.bangla(it)
                EventLog.add(
                    "VOICE",
                    banglaVoice?.let { v -> "Bangla voice: ${v.name}" + if (v.isNetworkConnectionRequired) " (needs internet)" else "" }
                        ?: "No Bangla voice on the phone, so Bangla messages can't be read aloud. Add one in Settings → " +
                            "Google speech services → Install voice data → Bangla.",
                )
            }
            ttsStarted.complete(Unit)
            EventLog.add(
                "VOICE",
                if (ttsReady) "Voice engine ready (${engine ?: "phone default"})" else "Voice engine failed to start ($status)",
            )
        }, engine)
    }

    /** The microphone, plus location once it's allowed, so the weather works with the phone locked. */
    private fun wantedForegroundTypes(): Int {
        val mic = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        return if (PhoneLocation.hasPermission(this)) mic or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else mic
    }

    /** Puts Nova mode in the foreground with [types]; false if Android refused. */
    private fun goForeground(types: Int): Boolean = try {
        startForeground(NOTIFICATION_ID, buildNotification(), types)
        foregroundTypes = types
        true
    } catch (e: Exception) {
        EventLog.add("NOVA", "Android refused Nova mode (types $types): ${e.message}")
        false
    }

    /** Location was allowed while Nova mode was on: start using it (the app is on screen, so Android allows it). */
    private fun updateForegroundTypes() {
        if (!_running.value) return
        val wanted = wantedForegroundTypes()
        if (wanted != foregroundTypes && goForeground(wanted)) {
            EventLog.add("NOVA", "Nova mode can now use your location for the weather")
        }
    }

    /** Listens for "Hey Nova" while Nova mode is on and the setting allows it, except during a conversation. */
    private fun updateWakeListening() {
        wakeJob?.cancel()
        if (!_running.value || !NovaSettings.wakeWord(this)) {
            stopWakeListening()
            return
        }
        if (testJob?.isActive == true) return // a conversation or test has the mic; it calls this again when done
        if (helmet.connectedHeadsets().isEmpty()) {
            narrowbandNow.clear() // the next connection gets measured afresh
            reopensThisConnection.clear()
        }
        // Asleep: with no headset connected, Nova doesn't use the mic at all (saves battery). She stays
        // on, so she wakes up by herself when the helmet or earbuds connect.
        val sleep = NovaSettings.sleepWithoutHeadset(this) && helmet.connectedHeadsets().isEmpty()
        if (sleep) {
            stopWakeListening()
            setAsleep(true)
            return
        }
        if (setAsleep(false)) greetHeadset(waking = true)
        wakeJob = scope.launch {
            readyJob?.join() // open the headset mic only after she has spoken
            // Which mic, decided by the tested policy (brain/audio/WakeMic.kt): the headset mic unless music
            // plays (smart mode), a call has it, or its mic is proven unable to hear "Hey Nova".
            val device = helmet.micLinkDeviceName()
            val keepDuringMusic = NovaSettings.keepHeadsetDuringMusic(this@NovaService)
            val choice = WakeMicPolicy.choose(
                WakeSituation(
                    headsetWake = NovaSettings.headsetWake(this@NovaService),
                    headsetMic = helmet.hasMicLinkTarget(),
                    inPhoneCall = inPhoneCall(),
                    musicPlaying = musicPlaying(),
                    keepHeadsetDuringMusic = keepDuringMusic,
                    record = device?.let { NovaSettings.micRecord(this@NovaService, it) },
                    narrowbandThisConnection = device != null && device in narrowbandNow,
                    nowMs = System.currentTimeMillis(),
                ),
            )
            val useHeadset = choice.mic == WakeMic.HEADSET
            if (wakeListener?.isListening == true && useHeadset == wakeOnHeadset) return@launch
            if (choice.why != lastWakeWhy) {
                lastWakeWhy = choice.why
                EventLog.add("WAKE", "\"Hey Nova\" uses the ${if (useHeadset) "headset" else "phone's"} mic: ${choice.why}")
            }
            withContext(Dispatchers.IO) { wakeListener?.stop() }
            if (useHeadset) {
                // Music paused by Nova comes back a moment after she finishes, and a call she just
                // placed shows up a moment later too: wait for those before opening the headset mic.
                delay(1_500)
                if (inPhoneCall() || (musicPlaying() && !keepDuringMusic)) return@launch updateWakeListening()
            } else if (wakeOnHeadset) {
                helmet.closeMicLink()
            }
            val linked = useHeadset && helmet.openMicLink()
            wakeOnHeadset = linked
            // The check (every 30 s) tries the headset again, since the right mic and this one differ.
            if (useHeadset && !linked) EventLog.add("WAKE", "The headset's mic link didn't open, so the phone's mic listens for now")
            val listener = wakeListener
                ?: WakeWordListener(applicationContext) { phrase -> mainHandler.post { greet(phrase) } }
                    .also { wakeListener = it }
                    .also { it.onSilentMic = { mainHandler.post { if (checkMicAfterRestart && !inPhoneCall()) onMicBlocked() } } }
                    .also { it.onMicQuality = { narrowband -> mainHandler.post { onMicMeasured(narrowband) } } }
                    .also { it.onPhoneMicQuality = { thin -> mainHandler.post { onPhoneMicMeasured(thin) } } }
            listener.micName = if (linked) "the headset mic" else "the phone mic"
            listener.start()
            showWakeStatus(
                when {
                    linked -> "Say \"Hey Nova\": listening through ${device ?: "your headset"}"
                    useHeadset -> "Say \"Hey Nova\": listening through the phone for now, because the headset's mic link didn't open"
                    else -> "Say \"Hey Nova\": listening through the phone, because ${choice.why}"
                },
            )
        }
    }

    /**
     * The headset mic's quality was measured on this link. What to do comes from the tested policy
     * (WakeMicPolicy.afterMeasure): reopen a bad link, stay on a headset that can do full quality, or use
     * the phone's mic for the rest of this connection with one that never could.
     */
    /** After a conversation: whether "Hey Nova" will want the headset's mic next (so its link can stay open). */
    private fun keepLinkForWake(): Boolean =
        _running.value && NovaSettings.wakeWord(this) && NovaSettings.headsetWake(this) && !inPhoneCall() && !musicPlaying()

    /** The phone's own mic came up in phone-call quality, so "Hey Nova" listens with its plain mic until Nova is off. */
    private var phoneMicPlainAuto = false

    /**
     * After each start on the phone's own mic: its call-processed source sometimes comes back in phone-call
     * quality after a conversation (28 Nov, measured on the user's missed "Hey Nova"), and then the detector
     * can't hear anyone. The plain mic (VOICE_RECOGNITION) has no call processing; it loses the echo
     * canceller, which only matters for music from the phone's own speaker.
     */
    private fun onPhoneMicMeasured(thin: Boolean) {
        val listener = wakeListener ?: return
        if (!thin || listener.plainPhoneMic || wakeOnHeadset || wakeCount != null) return
        phoneMicPlainAuto = true
        EventLog.add("WAKE", "The phone's mic came up in phone-call quality, which \"Hey Nova\" can't hear: listening with its plain mic instead")
        usePlainPhoneMic(true)
    }

    private fun onMicMeasured(narrowband: Boolean) {
        val name = helmet.micLinkDeviceName() ?: return
        val record = NovaSettings.micRecord(this, name)
        val reopens = reopensThisConnection.getOrDefault(name, 0)
        val action = WakeMicPolicy.afterMeasure(narrowband, record, reopens)
        NovaSettings.saveMicRecord(this, name, WakeMicPolicy.remember(record, narrowband, action, System.currentTimeMillis()))
        when (action) {
            LinkAction.Keep -> reopensThisConnection.remove(name)
            is LinkAction.Reopen -> {
                if (testJob?.isActive == true) return
                reopensThisConnection[name] = reopens + 1
                EventLog.add("WAKE", "$name's mic came up in phone-call quality: reopening the link in ${action.waitMs / 1000} s to get full quality back")
                stopWakeListening()
                reopenUntil = SystemClock.elapsedRealtime() + action.waitMs + 3_000 // the check leaves it alone meanwhile
                mainHandler.postDelayed({ updateWakeListening() }, action.waitMs)
            }
            LinkAction.StayOnHeadset -> EventLog.add(
                "WAKE",
                "$name's mic is still phone-call quality. \"Hey Nova\" stays on it: it still hears you, and the phone's mic can't through a helmet",
            )
            LinkAction.UsePhoneMic -> {
                narrowbandNow += name
                EventLog.add("WAKE", "$name's mic gives only phone-call quality, even after reopening the link")
                if (testJob?.isActive != true) {
                    stopWakeListening()
                    updateWakeListening() // now with the phone's mic
                }
            }
        }
    }

    /**
     * Every 30 s while Nova is on and idle: is "Hey Nova" listening, on the right mic, and hearing anything?
     * If not, it's put right and logged. Before, any wrong state (a stopped listener, a dead link, the
     * wrong mic) lasted until Nova was restarted.
     */
    private val wakeCheck = object : Runnable {
        override fun run() {
            mainHandler.postDelayed(this, WAKE_CHECK_MS)
            checkWakeListening()
        }
    }

    private fun checkWakeListening() {
        if (!_running.value || !NovaSettings.wakeWord(this) || asleep == true) return
        val now = SystemClock.elapsedRealtime()
        if (now < reopenUntil || testJob?.isActive == true || readyJob?.isActive == true || wakeJob?.isActive == true || inPhoneCall()) return
        val listener = wakeListener
        if (listener == null || !listener.isListening) {
            EventLog.add("WAKE", "Check: \"Hey Nova\" wasn't listening, so it starts again")
            updateWakeListening()
            return
        }
        val stalled = now - listener.lastAudioAt > 5_000
        val dead = wakeOnHeadset && now - listener.lastSoundAt > 10_000
        if ((stalled || dead) && now - lastWakeRepairAt > 60_000) {
            lastWakeRepairAt = now
            EventLog.add(
                "WAKE",
                "Check: " + (if (stalled) "the mic stopped sending audio" else "the headset mic has sent only silence for ${(now - listener.lastSoundAt) / 1000} s") +
                    ", so it's opened again",
            )
            stopWakeListening()
            reopenUntil = now + 4_000
            mainHandler.postDelayed({ updateWakeListening() }, 1_000)
            return
        }
        updateWakeListening() // changes nothing unless the right mic changed (music, a call, a headset)
    }

    /** Shows in the notification which mic "Hey Nova" is using, so it's never a mystery. */
    private fun showWakeStatus(text: String) {
        if (text == wakeStatus) return
        wakeStatus = text
        if (_running.value) getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification())
    }

    /** Records whether Nova is asleep and shows it in the notification; true if she just woke up or was just turned on. */
    private fun setAsleep(value: Boolean): Boolean {
        if (asleep == value) return false
        val wasAsleep = asleep
        asleep = value
        EventLog.add("NOVA", if (value) "No headset connected: Nova sleeps until one connects" else "Nova is awake")
        if (_running.value) getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification())
        return wasAsleep != false && !value // also right after Nova is turned on (null), so you know she's ready
    }

    /**
     * The mic only gives silence: Android started Nova (after a restart or update) without mic
     * access. Opening the app once fixes it, so a notification asks you to tap it.
     */
    private fun onMicBlocked() {
        if (micBlocked) return
        micBlocked = true
        EventLog.add("NOVA", "Android started Nova without the microphone. Opening the app once fixes it.")
        val open = PendingIntent.getActivity(this, 3, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        getSystemService(NotificationManager::class.java).notify(
            2,
            Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("Tap to finish turning Nova on")
                .setContentText("After a restart, Android needs you to open SuperNova once so Nova can hear you.")
                .setContentIntent(open)
                .setAutoCancel(true)
                .build(),
        )
    }

    /**
     * Nova woke up with a headset, or one just connected: the ride briefing if it's due (a headset is
     * connected, it's on in Settings, and the last one was at least 2 hours ago), otherwise, on waking,
     * "SuperNova is ready." In its own job, so a second headset event (music and call audio connect
     * separately) can't cut it off; the "Hey Nova" mic opens once it's done.
     */
    private fun greetHeadset(waking: Boolean) {
        val now = System.currentTimeMillis()
        // Remembered across restarts: on 27 Nov, turning Nova off and on gave the same briefing 3 times in a minute.
        val lastBriefingAt = NovaSettings.lastBriefingAt(this)
        val due = NovaSettings.rideBriefing(this) && helmet.connectedHeadsets().isNotEmpty() &&
            now - lastBriefingAt >= BRIEFING_EVERY_MS && testJob?.isActive != true && !inPhoneCall()
        if (!due) {
            if (waking) readyJob = scope.launch { withAudioFocus(callAudio = false) { say("SuperNova is ready.") } }
            return
        }
        val since = if (lastBriefingAt > 0) maxOf(lastBriefingAt, now - 12 * 60 * 60_000L) else now - 3 * 60 * 60_000L
        NovaSettings.setLastBriefingAt(this, now)
        readyJob = scope.launch {
            val brief = Briefing.compose(briefingInfo(since))
            EventLog.add("BRIEF", "Ride briefing: ${brief.text}")
            if (brief.offersToRead) {
                assistant.offerToRead() // "Shall I read them?": a yes reads them
                greet(intro = brief.text)
            } else {
                withAudioFocus(callAudio = false) { say(brief.text) }
            }
        }
    }

    /** What the briefing tells you about, gathered at once; the weather is skipped if it takes over 3 s. */
    private suspend fun briefingInfo(since: Long): BriefingInfo = coroutineScope {
        val weatherNow = async { withTimeoutOrNull(3_000) { runCatching { weatherHereOrNull() }.getOrNull() } }
        val calls = withContext(Dispatchers.IO) { CallWatch.missedSince(this@NovaService, since) }
        val messages = MessageInbox.unread().filter { it.group == null && it.time >= since }.map { it.sender }
        val now = System.currentTimeMillis()
        val reminder = Reminders.all(this@NovaService).filter { !it.timer && it.at in now..(now + 2 * 60 * 60_000L) }.minByOrNull { it.at }
        val clock = LocalDateTime.now()
        val event = withContext(Dispatchers.IO) {
            Agenda.nextSoon(PhoneCalendar.events(this@NovaService, clock, clock.plusHours(Agenda.BRIEFING_HOURS)), clock)
        }
        // Said in the briefing minutes before it starts: no heads-up for it a moment later.
        if (event != null && java.time.Duration.between(clock, event.start).toMinutes() <= Agenda.HEADS_UP_MINUTES + 5) {
            calendarHeadsUps += Agenda.key(event)
        }
        BriefingInfo(
            now = clock,
            name = yourName(),
            weather = weatherNow.await(),
            missedCalls = calls,
            messagesFrom = messages,
            nextEvent = event,
            nextReminder = reminder?.let { LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(it.at), java.time.ZoneId.systemDefault()) to it.text },
            battery = getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY),
        )
    }

    // Heads-ups while riding (see HeadsUp and Agenda): the phone's battery low, an event about to start, rain coming.
    private var lastRainHeadsUpAt = 0L
    private var lastWeatherCheckAt = 0L
    private var batteryWarned = false

    /** The calendar events Nova already gave a heads-up for (Agenda.key), so each gets one. */
    private val calendarHeadsUps = mutableSetOf<String>()

    private val rideWatch = object : Runnable {
        override fun run() {
            mainHandler.postDelayed(this, RIDE_WATCH_MS)
            updateRideRecorder() // in case a headset change was missed
            checkHeadsUps()
        }
    }

    /**
     * Every 5 minutes while a headset is connected: the battery and the calendar each time, the weather every 20
     * minutes. Each heads-up is said once, at most one per check, never during a conversation or a call (it
     * waits for the next check instead).
     */
    private fun checkHeadsUps() {
        if (!_running.value || !NovaSettings.headsUps(this) || helmet.connectedHeadsets().isEmpty()) return
        if (testJob?.isActive == true || inPhoneCall()) return
        val batteries = getSystemService(BatteryManager::class.java)
        val level = batteries.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val charging = batteries.isCharging
        if (charging || level > HeadsUp.LOW_BATTERY + 10) batteryWarned = false // charged again: it may warn again later
        val low = HeadsUp.battery(level, charging)
        if (low != null && !batteryWarned) {
            batteryWarned = true
            EventLog.add("HEADS-UP", low)
            sayReminder(low)
            return
        }
        scope.launch {
            val clock = LocalDateTime.now()
            val soon = withContext(Dispatchers.IO) {
                Agenda.dueSoon(PhoneCalendar.events(this@NovaService, clock, clock.plusMinutes(Agenda.HEADS_UP_MINUTES + 1)), clock)
            }
            if (soon != null && Agenda.key(soon) !in calendarHeadsUps && testJob?.isActive != true && !inPhoneCall()) {
                calendarHeadsUps += Agenda.key(soon)
                val text = Agenda.headsUp(soon, clock)
                EventLog.add("HEADS-UP", text)
                sayReminder(text)
                return@launch
            }
            val now = System.currentTimeMillis()
            if (now - lastWeatherCheckAt < WEATHER_CHECK_MS || now - lastRainHeadsUpAt < HeadsUp.RAIN_EVERY_MS) return@launch
            lastWeatherCheckAt = now
            val weather = withTimeoutOrNull(8_000) { runCatching { weatherHereOrNull() }.getOrNull() } ?: return@launch
            val text = HeadsUp.rain(weather, LocalDateTime.now()) ?: return@launch
            if (testJob?.isActive == true || inPhoneCall()) return@launch
            lastRainHeadsUpAt = System.currentTimeMillis()
            EventLog.add("HEADS-UP", text)
            sayReminder(text)
        }
    }

    /** The weather where you are (rounded to about a kilometre), or null without location or internet. */
    private suspend fun weatherHereOrNull(): com.supernova.brain.weather.Weather? {
        if (!PhoneLocation.hasPermission(this) || !PhoneLocation.isTurnedOn(this)) return null
        val here = PhoneLocation.find(this) ?: return null
        return weather.forecast(round2(here.latitude), round2(here.longitude))
    }

    private fun stopWakeListening() {
        wakeJob?.cancel()
        wakeListener?.stop()
        if (wakeOnHeadset) {
            helmet.closeMicLink()
            wakeOnHeadset = false
        }
    }

    /** True while a music, video or game app is playing sound. */
    private fun musicPlaying(): Boolean = audioManager.activePlaybackConfigurations.any { it.isMusic() }

    private fun AudioPlaybackConfiguration.isMusic(): Boolean =
        audioAttributes.usage == AudioAttributes.USAGE_MEDIA || audioAttributes.usage == AudioAttributes.USAGE_GAME

    private var musicWasPlaying = false

    /** Music started or stopped: switch "Hey Nova" between the headset mic and the phone mic. */
    private val musicWatcher = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>) {
            val playing = configs.any { it.isMusic() }
            if (playing == musicWasPlaying) return
            musicWasPlaying = playing
            mainHandler.removeCallbacks(musicChanged)
            // Switch away from the headset mic quickly when music starts; wait a little when it
            // stops, so the gap between two songs doesn't flip back and forth.
            mainHandler.postDelayed(musicChanged, if (playing) 300L else 4_000L)
        }
    }

    private val musicChanged = Runnable { if (testJob?.isActive != true) updateWakeListening() }

    /** A real phone call is ringing or going on: the headset's call audio belongs to it. */
    private fun inPhoneCall(): Boolean =
        callState != TelephonyManager.CALL_STATE_IDLE ||
            audioManager.mode == AudioManager.MODE_IN_CALL || audioManager.mode == AudioManager.MODE_RINGTONE

    /** A headset connected or disconnected: listen for "Hey Nova" through the right mic. */
    private val headsetWatcher = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            if (addedDevices.any { it.isBluetooth() }) {
                mainHandler.postDelayed({
                    // Already awake: the ride briefing, if it's due. Asleep: waking up says it (updateWakeListening).
                    if (asleep == false) greetHeadset(waking = false)
                    updateWakeListening()
                    updateRideRecorder()
                }, 1_500)
            }
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            if (removedDevices.any { it.isBluetooth() } && testJob?.isActive != true) {
                if (wakeOnHeadset) stopWakeListening()
                mainHandler.postDelayed({
                    updateWakeListening() // may go to sleep: no headset left
                    updateRideRecorder()
                }, 500)
            }
        }

        private fun AudioDeviceInfo.isBluetooth() =
            type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                type == AudioDeviceInfo.TYPE_BLE_HEADSET
    }

    // ---- Nova on the screen, like Siri ----

    private val floatingMark by lazy { NovaOverlay(this) { endConversationByTap() } }

    /** The screen is on and unlocked: someone is using the phone. */
    private val screenInUse = MutableStateFlow(false)
    private var floatingMarkJob: Job? = null

    private val screenWatcher = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            screenInUse.value = isScreenInUse()
        }
    }

    private fun isScreenInUse(): Boolean =
        getSystemService(PowerManager::class.java).isInteractive && !getSystemService(KeyguardManager::class.java).isKeyguardLocked

    /**
     * While you talk to Nova with the phone unlocked, her supernova floats at the bottom of the screen over
     * whatever app is open (not over her own app, whose home screen shows it already, and never on the lock
     * screen). Needs the setting and Android's "Appear on top" permission.
     */
    private fun watchScreenForMark() {
        screenInUse.value = isScreenInUse()
        val events = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT) // unlocked
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(screenWatcher, events, Context.RECEIVER_NOT_EXPORTED) else registerReceiver(screenWatcher, events)
        floatingMarkJob = scope.launch {
            combine(_talking, appOnScreen, screenInUse) { talking, appOpen, inUse -> talking && !appOpen && inUse }
                .distinctUntilChanged()
                .collect { show ->
                    if (show && NovaSettings.onScreen(this@NovaService)) {
                        if (!floatingMark.show() && !floatingMark.allowed()) EventLog.add("NOVA", "Nova can't appear on the screen: allow \"Appear on top\" in Settings")
                    } else {
                        floatingMark.hide()
                    }
                }
        }
    }

    private fun stopWatchingScreen() {
        floatingMarkJob?.cancel()
        floatingMarkJob = null
        runCatching { unregisterReceiver(screenWatcher) }
        floatingMark.hide()
    }

    /** Tapping her supernova on the screen ends the conversation, like tapping Siri away. */
    private fun endConversationByTap() {
        if (!_talking.value) return
        EventLog.add("NOVA", "Conversation ended by tapping Nova on the screen")
        tts?.stop()
        testJob?.cancel()
    }

    private fun stopRideMode() {
        testJob?.cancel()
        testJob = null
        audioManager.unregisterAudioDeviceCallback(headsetWatcher)
        MessageInbox.onNew = null
        MessageInbox.clear()
        CallWatch.onEvent = null
        CallWatch.onRingingNumber = null
        stopCallListening?.invoke()
        stopCallListening = null
        asleep = null
        audioManager.unregisterAudioPlaybackCallback(musicWatcher)
        mainHandler.removeCallbacks(musicChanged)
        mainHandler.removeCallbacks(wakeCheck)
        mainHandler.removeCallbacks(rideWatch)
        mainHandler.removeCallbacks(wakeCountOver)
        if (wakeCount != null) WakeTestRecorder.stop(filesDir)?.let { EventLog.add("TEST", "\"Hey Nova\" test stopped early: $it") }
        phoneMicPlainAuto = false
        wakeCount = null
        rideRecorder.stop()
        stopWatchingScreen()
        wakeStatus = null
        lastWakeWhy = null
        stopWakeListening()
        wakeListener?.release()
        wakeListener = null
        mediaSession?.release()
        mediaSession = null
        telephonyCallback?.let { getSystemService(TelephonyManager::class.java).unregisterTelephonyCallback(it) }
        telephonyCallback = null
        tts?.shutdown()
        tts = null
        ttsReady = false
        helmet.closeMicLink()
        if (_running.value) EventLog.add("NOVA", "Nova mode off")
        _running.value = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, NovaService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val talk = PendingIntent.getForegroundService(
            this, 2, Intent(this, NovaService::class.java).setAction(ACTION_TALK), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Nova is on")
            .apply {
                val text = if (asleep == true) "Asleep until your headset connects. Tap Talk to Nova to use her now."
                else wakeStatus ?: "Say \"Hey Nova\", or tap Talk to Nova"
                setContentText(text)
                setStyle(Notification.BigTextStyle().bigText(text))
            }
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(
                Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_notification), "Talk to Nova", talk)
                    .build(),
            )
            .addAction(
                Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_notification), "Stop", stop)
                    .build(),
            )
            .build()
    }

    // ---- What the phone receives: headset buttons and calls ----

    private fun setUpMediaSession() {
        val session = MediaSession(this, "SuperNovaLab")
        session.setCallback(object : MediaSession.Callback() {
            override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
                val event = IntentCompat.getParcelableExtra(mediaButtonIntent, Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
                if (event != null) logButton(event)
                return true
            }
        }, mainHandler)
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                        PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS,
                )
                .setState(PlaybackState.STATE_PAUSED, 0L, 1f)
                .build(),
        )
        session.isActive = false // only the "Send button presses to this app" test turns it on
        mediaSession = session
    }

    private fun logButton(event: KeyEvent) {
        val key = KeyEvent.keyCodeToString(event.keyCode).removePrefix("KEYCODE_")
        when {
            event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 -> EventLog.add("BUTTON", "$key pressed")
            event.action == KeyEvent.ACTION_DOWN -> EventLog.add("BUTTON", "$key held (repeat ${event.repeatCount})")
            event.isLongPress -> EventLog.add("BUTTON", "$key long press")
        }
    }

    private fun watchCalls() {
        if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            EventLog.add("CALL", "Can't watch calls without the Phone permission")
            return
        }
        val callback = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
            override fun onCallStateChanged(state: Int) {
                val previous = callState
                val wasIdle = callState == TelephonyManager.CALL_STATE_IDLE
                callState = state
                onPhoneCallState(previous, state)
                // A real call needs the headset's call audio: switch "Hey Nova" to the phone mic until it ends.
                if (wakeOnHeadset && state != TelephonyManager.CALL_STATE_IDLE && testJob?.isActive != true) {
                    stopWakeListening()
                    updateWakeListening()
                } else if (!wasIdle && state == TelephonyManager.CALL_STATE_IDLE) {
                    mainHandler.postDelayed({ updateWakeListening() }, 1_500)
                }
                EventLog.add(
                    "CALL",
                    when (state) {
                        TelephonyManager.CALL_STATE_IDLE -> "No call"
                        TelephonyManager.CALL_STATE_RINGING -> "Phone is ringing"
                        TelephonyManager.CALL_STATE_OFFHOOK -> "Call in progress (or dialling)"
                        else -> "Call state $state"
                    },
                )
            }
        }
        try {
            getSystemService(TelephonyManager::class.java).registerTelephonyCallback(mainExecutor, callback)
            telephonyCallback = callback
        } catch (e: SecurityException) {
            EventLog.add("CALL", "Can't watch calls: ${e.message}")
        }
    }

    // ---- Tests ----

    /** The "Hey Nova" test in progress: how many times she heard it so far. */
    private var wakeCount: WakeCount? = null

    private class WakeCount {
        var heard = 0
    }

    private val wakeCountOver = Runnable { finishWakeCount() }

    /**
     * The "Hey Nova" test: for a minute (or 10 hits), each "Hey Nova" is counted with a short beep and Nova
     * goes straight back to listening, so you can say it 10 times and hear how many she caught. Missed tries
     * are saved as wake-miss-*.wav as always, for tuning on the PC. Her instructions avoid the wake phrase,
     * so her own voice can't set it off. [plainMic]: the phone's own mic without call processing, to
     * compare the two in the same place (it changes nothing with a headset, which uses its own mic).
     */
    private fun startWakeCount(plainMic: Boolean = false) {
        if (!NovaSettings.wakeWord(this)) {
            EventLog.add("TEST", "Turn on \"Hey Nova\" in Settings first")
            return
        }
        if (wakeCount != null || testJob?.isActive == true) {
            EventLog.add("TEST", "Wait: a test or conversation is still running")
            return
        }
        wakeCount = WakeCount()
        WakeTestRecorder.start() // the whole minute, quiet tries too, for finding each miss on the PC
        mainHandler.postDelayed(wakeCountOver, WAKE_COUNT_MS)
        EventLog.add(
            "TEST",
            "\"Hey Nova\" test${if (plainMic) " with the plain phone mic" else ""}: say it $WAKE_COUNT_TRIES times in the next minute, a few seconds apart",
        )
        scope.launch {
            withAudioFocus(callAudio = wakeOnHeadset) {
                say("Ready for the test. Call me ten times, a few seconds apart. I'll beep each time I hear you.", viaCallAudio = wakeOnHeadset)
            }
        }
        usePlainPhoneMic(plainMic)
    }

    /** Listens with the phone's plain mic or its usual call-processed one (restarting the listener to switch). */
    private fun usePlainPhoneMic(plain: Boolean) {
        val listener = wakeListener
        if (listener == null || listener.plainPhoneMic == plain) {
            updateWakeListening()
            return
        }
        listener.plainPhoneMic = plain
        scope.launch {
            withContext(Dispatchers.IO) { listener.stop() }
            updateWakeListening()
        }
    }

    /** Counts one "Hey Nova" during the test. Returns false when no test is running. */
    private fun countWake(): Boolean {
        val count = wakeCount ?: return false
        count.heard++
        EventLog.add("TEST", "\"Hey Nova\" test: heard ${count.heard} at ${"%.1f".format(java.util.Locale.US, WakeTestRecorder.elapsed())} s")
        Beeper.beep(ToneGenerator.TONE_PROP_ACK, 150, if (wakeOnHeadset) AudioManager.STREAM_VOICE_CALL else AudioManager.STREAM_MUSIC)
        updateWakeListening() // straight back to listening for the next one
        if (count.heard >= WAKE_COUNT_TRIES) finishWakeCount()
        return true
    }

    private fun finishWakeCount() {
        val count = wakeCount ?: return
        wakeCount = null
        mainHandler.removeCallbacks(wakeCountOver)
        val recording = WakeTestRecorder.stop(filesDir)
        val plain = wakeListener?.plainPhoneMic == true
        EventLog.add(
            "TEST",
            "\"Hey Nova\" test${if (plain) " with the plain phone mic" else ""}: heard it ${count.heard} times in a minute" +
                (recording?.let { " (everything the mic heard: $it)" } ?: ""),
        )
        if (plain != phoneMicPlainAuto) usePlainPhoneMic(phoneMicPlainAuto) // back to the mic it measured best
        if (!_running.value) return
        val times = if (count.heard == 1) "once" else "${count.heard} times"
        scope.launch {
            withAudioFocus(callAudio = wakeOnHeadset) { say("Test done. I heard you $times.", viaCallAudio = wakeOnHeadset) }
        }
    }

    private fun runTest(test: Test, number: String?) {
        if (test == Test.WAKE_COUNT || test == Test.WAKE_COUNT_PLAIN) {
            startWakeCount(plainMic = test == Test.WAKE_COUNT_PLAIN)
            return
        }
        if (testJob?.isActive == true) {
            EventLog.add("TEST", "Wait: another test is still running")
            return
        }
        wakeJob?.cancel()
        testJob = scope.launch {
            withContext(Dispatchers.IO) { wakeListener?.stop() } // tests need the mic
            if (wakeOnHeadset) {
                helmet.closeMicLink()
                wakeOnHeadset = false
            }
            if (test.countdown) {
                EventLog.add("TEST", "${test.label} starts in 10 seconds. Lock the phone now if you want to test that.")
                delay(COUNTDOWN_MS)
                Beeper.beep()
                delay(400)
            }
            EventLog.add("TEST", "${test.label}: started")
            when (test) {
                Test.RECORD -> testRecording()
                Test.MIC_LINK -> testMicLink()
                Test.SPEECH -> testSpeech()
                Test.VOICE_MEDIA -> testVoice(throughMicLink = false)
                Test.VOICE_CALL -> testVoice(throughMicLink = true)
                Test.CALL -> testCall(number)
                Test.TAKE_BUTTONS -> takeMediaButtons()
            }
            EventLog.add("TEST", "${test.label}: finished")
            testJob = null
            updateWakeListening()
        }
    }

    private suspend fun testRecording() {
        val linked = helmet.openMicLink()
        try {
            EventLog.add(
                "MIC",
                if (linked) "Say something now (5 seconds)…" else "Using the phone mic instead. Say something now (5 seconds)…",
            )
            val recording = helmet.record(seconds = 5)
            if (recording == null) {
                EventLog.add("MIC", "Couldn't start recording")
                return
            }
            val silent = if (recording.peakDb <= -90) " (silence: Android may have blocked the mic)" else ""
            EventLog.add(
                "MIC",
                "Recorded from ${recording.source}: peak ${recording.peakDb} dB, average ${recording.averageDb} dB$silent",
            )
            val file = File(filesDir, "lab-rec-${fileTime()}.wav")
            helmet.saveWav(recording, file)
            EventLog.add("MIC", "Saved ${file.name}. Playing it back…")
            helmet.play(recording, throughMicLink = linked)
        } finally {
            helmet.closeMicLink()
        }
    }

    private suspend fun testMicLink() {
        if (!helmet.openMicLink()) return
        try {
            EventLog.add("MIC", "The mic link stays open for 30 seconds. Listen to how your music sounds now.")
            delay(30_000)
        } finally {
            helmet.closeMicLink()
            EventLog.add("MIC", "Mic link closed. Music should sound normal again.")
        }
    }

    private suspend fun testSpeech() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            EventLog.add("SPEECH", "This phone has no speech recognizer available")
            return
        }
        helmet.openMicLink()
        try {
            EventLog.add("SPEECH", "Say something, for example \"call mom\"")
            val guesses = withTimeoutOrNull(20_000) { listenOnce() }.orEmpty()
            EventLog.add(
                "SPEECH",
                if (guesses.isEmpty()) "Nothing recognised" else "Heard: ${guesses.joinToString(" | ") { "\"$it\"" }}",
            )
        } finally {
            helmet.closeMicLink()
        }
    }

    /**
     * Listens once and returns the recognizer's guesses, most likely first. The beep plays only once
     * the recognizer is really listening, so the first word you say isn't lost.
     */
    private suspend fun listenOnce(beepStream: Int? = null): List<String> = suspendCancellableCoroutine { cont ->
        val recognizer = SpeechRecognizer.createSpeechRecognizer(this)
        var lastPartial: String? = null // the recognizer's guess while you're still speaking
        heardSpeech = false
        fun finish(result: List<String>) {
            recognizer.destroy()
            if (cont.isActive) cont.resume(result)
        }
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                beepStream?.let { Beeper.beep(ToneGenerator.TONE_PROP_BEEP, 120, it) }
                EventLog.add("SPEECH", "Listening")
            }
            override fun onBeginningOfSpeech() {
                heardSpeech = true
                EventLog.add("SPEECH", "Hearing speech")
            }
            override fun onRmsChanged(rmsdB: Float) = VoiceLevel.heard(((rmsdB - 1f) / 9f).coerceIn(0f, 1f)) // about -2..10 dB
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(error: Int) {
                val rescued = lastPartial?.takeIf { error == SpeechRecognizer.ERROR_NO_MATCH }
                EventLog.add(
                    "SPEECH",
                    "Recognizer error: ${speechErrorName(error)}" + if (rescued != null) " (using its last guess: \"$rescued\")" else "",
                )
                finish(listOfNotNull(rescued))
            }
            override fun onResults(results: Bundle?) {
                finish(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty().filter { it.isNotBlank() })
            }
            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull { it.isNotBlank() } ?: return
                if (text == lastPartial) return
                lastPartial = text
                // Google waits about 2 seconds of silence before it finishes. When what you've said is
                // already a complete command Nova knows ("call Ammu") and you pause briefly, finish now.
                mainHandler.postDelayed({
                    if (cont.isActive && lastPartial == text && assistant.understandsNow(text)) {
                        EventLog.add("SPEECH", "Finished early: \"$text\" is a complete command")
                        recognizer.stopListening()
                    }
                }, EARLY_FINISH_MS)
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        if (Build.VERSION.SDK_INT >= 33) {
            intent.putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, recognitionHints())
        }
        recognizer.startListening(intent)
        cont.invokeOnCancellation { mainHandler.post { recognizer.destroy() } }
    }

    /** Words Nova expects, so the recognizer leans towards them: her commands and your contacts' names. */
    private fun recognitionHints(): ArrayList<String> = ArrayList(
        listOf("call", "SIM one", "SIM two", "play", "pause", "next song", "what time is it", "weather", "read it", "reply", "remind me") +
            contacts.map { it.name }.take(150),
    )

    private suspend fun testVoice(throughMicLink: Boolean) {
        val linked = throughMicLink && helmet.openMicLink()
        if (throughMicLink && !linked) EventLog.add("VOICE", "No mic link; using the music audio instead")
        val text = if (linked) {
            "SuperNova is here, speaking through your headset's call audio. How can I help?"
        } else {
            "Hey, SuperNova is here. If you can hear me, my voice works. Your music comes back after this."
        }
        try {
            withAudioFocus(linked) { say(text, viaCallAudio = linked) }
        } finally {
            helmet.closeMicLink()
        }
    }

    /**
     * Keeps the last 10 s the "Hey Nova" mic heard as files/wake-manual-HHmmss.wav (the last 5), when you
     * started Nova by hand. On 28 Nov the user's missed tries never reached the saved misses (only loud
     * speech is saved, and other people's talk was louder), but the moment you give up and press the button
     * is right after them.
     */
    private fun keepManualStartClip() {
        runCatching {
            val last = java.io.File(filesDir, "wake-last.wav")
            if (!last.exists() || System.currentTimeMillis() - last.lastModified() > 5_000) return
            val name = "wake-manual-" + java.text.SimpleDateFormat("HHmmss", java.util.Locale.US).format(java.util.Date()) + ".wav"
            last.copyTo(java.io.File(filesDir, name), overwrite = true)
            filesDir.listFiles { f -> f.name.startsWith("wake-manual-") }.orEmpty()
                .sortedByDescending { it.lastModified() }.drop(5).forEach { it.delete() }
            EventLog.add("WAKE", "Started by hand: kept the last 10 s the mic heard as $name, in case \"Hey Nova\" was missed")
        }
    }

    /**
     * Starts a conversation with Nova: after "Hey Nova" ([wakePhrase]), the headset button, or the
     * Talk to Nova button.
     */
    private fun greet(wakePhrase: String? = null, intro: String? = null) {
        if (wakePhrase != null && countWake()) return // the "Hey Nova" test counts it instead of answering
        if (testJob?.isActive == true) {
            if (wakePhrase != null) updateWakeListening()
            return
        }
        wakeJob?.cancel()
        testJob = scope.launch {
            _talking.value = true
            val wasListening = wakeListener?.isListening == true
            withContext(Dispatchers.IO) { wakeListener?.stop() } // free the mic for the conversation
            // Started by hand (button, notification, app) while "Hey Nova" was listening: often right after
            // she missed it, so keep what the mic heard just before (stopping saved it as wake-last.wav).
            if (wakePhrase == null && intro == null && wasListening) keepManualStartClip()
            wakeOnHeadset = false // an open headset mic link now belongs to the conversation, which closes it
            try {
                conversationTurn(wakePhrase, intro)
            } finally {
                _talking.value = false
                testJob = null
                updateWakeListening()
                writeDiary()
            }
        }
    }

    /**
     * One conversation with Nova on a single connection. Music pauses the moment the button is
     * pressed, the headset's call audio opens, and Nova greets, listens and answers. She keeps
     * listening while she's waiting for an answer ("Which one?"). Calls and music commands are
     * carried out at the end, once the headset's call audio is free again.
     */
    private suspend fun conversationTurn(wakePhrase: String? = null, intro: String? = null) {
        val pressedAt = SystemClock.elapsedRealtime()
        fun sincePress() = "${SystemClock.elapsedRealtime() - pressedAt} ms after the button"
        val toCarryOut = mutableListOf<Command>()
        conversationStartedAt = System.currentTimeMillis() // what was said before this is "earlier" for the AI
        val musicBefore = musicPlaying() // Nova pauses it; it comes back when she's done
        withAudioFocus(callAudio = true) {
            val linked = helmet.openMicLink()
            try {
                // Nova answers at once with her voice: the day's first greeting, or a quick "Yes?". No beeps:
                // her voice is the cue, and a beep could cut off the end of what she said.
                // Gemini Live does the whole conversation (voice in, voice out), in its own voice from the first word.
                // Instant start: a short chime instead of a spoken greeting, and the mic is on from that moment, so
                // you can talk at once ("Hey Nova, call Ammu" in one breath). What you say while Gemini connects is
                // kept and sent the moment it's ready, with the "Hey Nova" itself first, so Gemini answers that too.
                // Before (27 Nov), the phone's own voice said "Hey rider! What's the plan?" (about 2 s, in a different
                // voice) while Gemini connected. If Live can't connect, the normal conversation below takes over.
                val live = if (intro == null && NovaSettings.liveVoice(this@NovaService)) {
                    newLiveSession(linked, toCarryOut, preRoll = if (wakePhrase != null) wakeListener?.takeWakeAudio() else null)
                } else {
                    null
                }
                if (live != null) {
                    var handedOver = false
                    try {
                        val chimeMs = Beeper.chime(callAudio = linked)
                        live.startMic(muteMs = chimeMs + 60) // the chime itself isn't sent
                        // Gemini usually connects in 1.1 s (1.9 s for the slowest tenth, 24–27 Nov). With no internet,
                        // don't leave you in silence after the chime: after 3.5 s, the normal way takes over.
                        if (withTimeoutOrNull(3_500) { live.connect() } == true) {
                            EventLog.add("LIVE", "Instant start: Gemini ready ${sincePress()}")
                            liveSession = live
                            handedOver = true // from here the conversation closes the session itself
                            try {
                                live.converse()
                            } finally {
                                liveSession = null
                                liveDraft = null // an unconfirmed message is never sent later
                            }
                            return@withAudioFocus
                        }
                    } finally {
                        // Not connected in time, or stopped while connecting (Nova turned off): close the connection
                        // and the mic it opened. Before 28 Nov, turning Nova off here left the mic recording.
                        if (!handedOver) live.cancel()
                    }
                    EventLog.add("LIVE", "Gemini Live didn't connect, so Nova talks the normal way")
                }
                val opening = intro // for example a new message: "Shall I read it?"
                    ?: greetingFor(wakePhrase).ifEmpty { Nova.shortGreeting(name = yourName()) }
                say(opening, viaCallAudio = linked)
                // Nova keeps listening after each answer, so you can carry on without "Hey Nova" again.
                var needAnswer = true // right after the greeting she's waiting for your request
                var askedQuestion = intro != null // she asked something only you can answer ("Which SIM?")
                var missed = false
                for (round in 1..MAX_ROUNDS) {
                    delay(SPEECH_TAIL_MS) // Bluetooth plays her last word a moment after the voice engine is done
                    EventLog.add("SPEECH", "Starting to listen through the ${if (linked) "headset" else "phone"} mic, ${sincePress()}")
                    val guesses = withTimeoutOrNull(if (needAnswer) 12_000 else 9_000) { listenOnce(null) }.orEmpty()
                    // "Emergency! Shall I …?" with no answer: you may not be able to speak, so she goes ahead.
                    val unanswered = if (guesses.isEmpty()) assistant.silenceMeansYes() else null
                    if (unanswered != null) {
                        EventLog.add("SOS", "No answer to the emergency question, so Nova goes ahead")
                        say(answerFor(NovaReply("", listOf(unanswered)), toCarryOut), viaCallAudio = linked)
                        break
                    }
                    if (guesses.isEmpty()) {
                        // Wind and engine noise in a helmet sound like speech to the recognizer, so silence
                        // or noise just ends the conversation quietly. Only when Nova asked you something
                        // ("Which SIM?") does she ask once more.
                        if (askedQuestion && !missed) {
                            missed = true
                            say("Sorry?", viaCallAudio = linked)
                            continue
                        }
                        EventLog.add("SPEECH", "Nothing (clear) was said, so the conversation ends quietly")
                        break
                    }
                    val heard = assistant.bestGuess(guesses)
                    val others = guesses.filter { it != heard }
                    EventLog.add(
                        "SPEECH",
                        "Heard: \"$heard\", ${sincePress()}" + if (others.isEmpty()) "" else " (other guesses: ${others.joinToString(" | ")})",
                    )
                    addChat(fromNova = false, heard)
                    val knewBefore = assistant.memory.facts()
                    val (reply, answer) = withPatience(linked, Nova.filler(heard)) {
                        val reply = assistant.handle(heard)
                        reply to answerFor(reply, toCarryOut)
                    }
                    brain?.takeProblems()?.forEach { EventLog.add("AI", it) }
                    val answeredBy = brain?.takeAnsweredBy()
                    answeredBy?.let { EventLog.add("AI", "Answered by $it") }
                    say(answer, viaCallAudio = linked, via = answeredBy?.name)
                    noteMemoryChanges(knewBefore)
                    if (reply.endsConversation) break
                    needAnswer = reply.expectsAnswer || askedToReply
                    askedQuestion = needAnswer
                    askedToReply = false
                    missed = false
                }
            } finally {
                // Straight back to listening for "Hey Nova" on the same headset link when nothing else needs the
                // headset: closing and reopening the link is when the R-01 comes back in phone-call quality, which
                // the detector can't hear (28 Nov: full quality on a session's first link; 0.14 % and then 0.001 %
                // above 4 kHz on the links reopened after a conversation, and reopening again didn't help). A call
                // or music command to carry out, or music to come back, needs the headset free: close it then.
                if (linked && toCarryOut.isEmpty() && !musicBefore && keepLinkForWake()) {
                    wakeOnHeadset = true // listening takes the open link back (or closes it if it picks the phone's mic)
                    EventLog.add("MIC", "Kept the headset's mic link open for \"Hey Nova\" (reopening it can lose full quality)")
                } else {
                    helmet.closeMicLink()
                }
            }
        }
        for (command in toCarryOut) {
            runCatching { carryOut(command) }.onFailure { EventLog.add("NOVA", "Couldn't do $command: ${it.message}") }
        }
    }

    /** Your name, if you told Nova ("my name is Rafi"), for her greetings. */
    private fun yourName(): String? = Facts.name(assistant.memory)

    /** "Good morning Nova" gets a good-morning greeting back; anything else gets [nextGreeting]. */
    private fun greetingFor(wakePhrase: String?): String {
        val said = wakePhrase?.let { phrase ->
            listOf("morning", "afternoon", "evening", "night").firstOrNull { phrase.contains(it, ignoreCase = true) }
        } ?: return nextGreeting()
        lastFullGreetingAt = SystemClock.elapsedRealtime()
        return Nova.greeting(said, LocalTime.now().hour, name = yourName())
    }

    /**
     * To be ready instantly, Nova only beeps and listens (""). She greets you once, the first time
     * you call her each day (remembered across restarts), or every time if you chose that in Settings.
     */
    private fun nextGreeting(): String {
        val today = java.time.LocalDate.now().toString()
        val prefs = getSharedPreferences("greeting", MODE_PRIVATE)
        val firstToday = prefs.getString("last_day", null) != today
        if (!NovaSettings.fullGreeting(this) && !firstToday) return ""
        prefs.edit().putString("last_day", today).apply()
        lastFullGreetingAt = SystemClock.elapsedRealtime()
        return Nova.greeting(null, LocalTime.now().hour, name = yourName())
    }

    private var liveSession: LiveSession? = null

    /**
     * Test: a conversation through Gemini Live. Phone actions it asks for go through Nova's usual
     * code (contacts, SIMs, weather…); calls and music happen after it ends, like in a normal
     * conversation. Null without a Gemini key (then Nova talks the normal way).
     */
    private fun newLiveSession(linked: Boolean, toCarryOut: MutableList<Command>, preRoll: ShortArray? = null): LiveSession? {
        val key = NovaSettings.aiKey(this, "Gemini") ?: return null.also { EventLog.add("LIVE", "No Gemini key, so the normal way") }
        // Only the name they told Nova ("My name is …"): friends use this app too, so never a made-up one.
        val greeting = yourName()?.let { "greeting by name, like \"Hey $it!\" or \"Yes, $it?\"" } ?: "greeting, like \"Hey!\" or \"Yes?\""
        // The language rule comes first: it matters most, and Gemini follows early instructions best.
        val instructions = """
            LANGUAGE RULE, MOST IMPORTANT: you speak ONLY English or Bangla (Bengali). Never any other language:
            no Spanish, Hindi, German or anything else, ever. The user is in Bangladesh and speaks English or
            Bangla through a noisy helmet microphone, so if their words sound like Spanish, Hindi or another
            language, they are really English or Bangla that you misheard. Answer in English, or in Bangla only
            when they clearly spoke a whole Bangla sentence.
            LISTENING RULE: if you only hear noise, a single short word, or a sentence that stops halfway, say nothing
            and wait: the user is probably still talking, and wind or traffic often sounds like a word. Only when they
            clearly asked you something you couldn't understand, say "Sorry, say that again?" in English.

        """.trimIndent() + "\n" + Nova.systemPrompt(
            java.time.LocalDateTime.now(),
            assistant.memory.facts(),
            earlierForAi(), // so she remembers earlier conversations
            Diary.forPrompt(DiaryStore.entries(), java.time.LocalDate.now()),
            situation = if (linked) Situation.ON_THE_GO else Situation.AT_THE_PHONE,
        ) + """

            You are talking live, by voice, in real time: keep it short, warm and natural, and react like a person.
            The conversation starts with the user calling you ("Hey Nova", which may sound like "Hey Noba"; or just
            silence after a button press). If they only called you, answer with a very short, warm $greeting,
            and wait. If they said more ("Hey Nova, call Ammu"), just do it.
            When a phone action returns text (a weather report, a question), say it in your own words.
            MESSAGES are different: read each message word for word as written, with who sent it. Never summarise,
            translate or guess what a message means. Many messages are in Bangla, or in Banglish (Bangla written in
            English letters, like "ami ashchi" or "Jacchi. Accha"): read those aloud in Bangla, as a Bangladeshi
            would say them, then carry on in English.
            When the user just says "play music" without naming anything, call play_music with "music" at once: it
            starts their music app. Don't ask what to play first.
            To stop Google Maps directions, call stop_navigation. To call family ("call my mother"), pass the word
            they used (mother); the phone finds the contact.
            Weather: just call get_weather; it already knows where the user is, so never ask for their location. For
            tomorrow, another day or the coming week, pass day (tomorrow, friday, week): the phone has 7 days of forecast.
            For anything you don't know for sure or that changes (news, sports scores, prices, opening hours, people,
            places, events), call web_search and answer from what it returns, in your own words. Never say you can't
            look things up or search online: you can.
            Sending a text, a reply, the busy message or the user's location takes two steps: call the action, read
            out word for word the exact message and recipient it gives you, ask "Shall I send it?", and call it again
            only after a clear yes. Never say it was sent until the action says so.
            Don't end the conversation yourself or say goodbye unless the user does; after answering, simply stop
            and wait. The user ends it by saying bye or thanks, or by staying quiet.
        """.trimIndent()
        return LiveSession(
            key = key,
            voice = NovaSettings.liveVoiceName(this),
            instructions = instructions,
            viaCallAudio = linked,
            preRoll = preRoll,
            onTool = { name, args ->
                val knewBefore = assistant.memory.facts()
                liveAction(name, args, toCarryOut).also { noteMemoryChanges(knewBefore) }
            },
            onYouSaid = { addChat(fromNova = false, it) },
            onNovaSaid = { addChat(fromNova = true, it, via = "Gemini Live", fromInbox = takeInboxFlag()) },
            isGoodbye = { assistant.isGoodbye(it) },
        )
    }

    private suspend fun liveAction(name: String, args: kotlinx.serialization.json.JsonObject, toCarryOut: MutableList<Command>): String {
        val command = com.supernova.brain.ai.Tools.toCommand(name, args) ?: return "Sorry, I can't do that from here yet."
        if (command is Command.SendText || command is Command.Reply || command is Command.ShareLocation || command is Command.SendBusyReply) {
            return liveSend(name, command, toCarryOut)
        }
        // SOS: Gemini asks once ("Shall I alert your emergency contacts?"); in an emergency there's no time for more.
        val reply = if (command == Command.Sos) assistant.runConfirmed(command) else assistant.runCommand(command)
        if (reply.expectsAnswer) return reply.speech // a question to ask the user, like "Which SIM?"
        val answer = answerFor(reply, toCarryOut)
        // Only a call, starting music, directions or an emergency call need the phone's audio, so only those end
        // the conversation. Reminders, timers, notes, volume or a pause keep it going.
        val needsAudio = command is Command.Call || command == Command.CallBack || command is Command.PlayMusic || command is Command.Navigate ||
            command == Command.Sos || (command is Command.Media && command.action != MediaAction.PAUSE && command.action != MediaAction.WHAT_IS_PLAYING)
        if (needsAudio && reply.actions.isNotEmpty()) liveSession?.endAfterThisTurn = true
        return answer.ifBlank { "Done." }
    }

    /**
     * A text, reply, busy message or location that Gemini Live wants to send. Gemini can't be trusted to
     * ask first (on 26 Nov it was told not to for the busy message), so the phone enforces it: the first
     * call sends nothing and hands back the exact words to read out; a later call sends exactly those
     * words, and only if your answer after Nova finished reading them out is a clear yes (SendConfirmation).
     */
    private suspend fun liveSend(tool: String, command: Command, toCarryOut: MutableList<Command>): String {
        val draft = liveDraft
        val session = liveSession
        if (draft != null && session != null && draft.command::class == command::class) {
            if (heardYesSince(session, draft.draftedAt)) {
                liveDraft = null
                EventLog.add("LIVE", "You said yes, so Nova sends what she read out")
                draft.sms?.let { return sendText(it) }
                return when (val c = draft.command) {
                    is Command.Reply -> sendReply(c.text, draft.target)
                    is Command.SendBusyReply -> sendBusyReply(c.note, draft.target)
                    else -> {
                        val reply = assistant.runConfirmed(c)
                        if (reply.expectsAnswer) reply.speech else answerFor(reply, toCarryOut).ifBlank { "Done." }
                    }
                }
            }
            if (command == draft.command) {
                // The same message, but no clear yes since she read it out: she asks again, and it stays unsent.
                liveDraft = LiveDraft(command, draft.target, SystemClock.elapsedRealtime(), draft.sms)
                return "NOT SENT: the user hasn't clearly said yes since you read it out. Ask \"Shall I send it?\" " +
                    "again, and call $tool again only after a clear yes."
            }
        }
        val target = MessageInbox.current
        var sms: Command.SendText? = null
        val readOut = when (command) {
            // Just after a missed call, the busy message goes to the caller by SMS.
            is Command.SendBusyReply if busyCaller() != null -> {
                val caller = busyCaller()!!
                val text = busySmsFor(caller, command.note) ?: return "I can't text ${caller.spoken}: I don't have their number."
                sms = text
                "Busy message by SMS to ${caller.spoken}: \"${text.text}\""
            }
            is Command.Reply -> {
                target ?: return "I don't know which message to reply to. Ask me to read your messages first."
                if (target.reply == null) return "I can't reply to ${target.appName} messages from here."
                "Reply to ${target.sender} on ${target.appName}: \"${command.text}\""
            }
            is Command.SendBusyReply -> {
                target ?: return "Who should I send it to? Ask me to read your messages first."
                if (target.reply == null) return "I can't reply to ${target.appName} messages from here."
                if (target.group != null) return "That message was in the ${target.group} group, so I won't send your busy message there."
                val text = com.supernova.brain.BusyMessage.text(NovaSettings.busyReplyTemplate(this), yourName(), command.note)
                "Busy message to ${target.sender} on ${target.appName}: \"$text\""
            }
            else -> {
                // Texts and location: Nova's usual steps find the contact ("Did you mean …?") and word the question.
                val reply = assistant.runCommand(command)
                if (!assistant.waitingForYes()) return reply.speech
                reply.speech.removeSuffix(" Say yes to send.")
            }
        }
        liveDraft = LiveDraft(command, target, SystemClock.elapsedRealtime(), sms)
        EventLog.add("LIVE", "Not sent yet, waiting for your yes: $readOut")
        return "NOT SENT YET. Read this to the user word for word: $readOut. Then ask \"Shall I send it?\" " +
            "Only after a clear yes, call $tool again. If they want changes, call $tool with the new words."
    }

    /**
     * True if your answer after Nova read out the message drafted at [draftedAt] is a clear yes. Google
     * writes down your words a moment after it decides you've finished, so this waits briefly for them,
     * and until nothing new has come for 0.3 s, so "Okay…" isn't taken as a yes before "…so what did it say?".
     */
    private suspend fun heardYesSince(session: LiveSession, draftedAt: Long): Boolean {
        val until = SystemClock.elapsedRealtime() + 1_500
        while (true) {
            val timeline = session.timeline()
            val now = SystemClock.elapsedRealtime()
            val settled = timeline.lastOrNull { it is LiveHeard.You }?.let { now - it.at >= 300 } ?: true
            if ((settled || now >= until) && SendConfirmation.saidYes(timeline, draftedAt)) return true
            if (now >= until) {
                val answer = SendConfirmation.lastAnswer(timeline, draftedAt)
                EventLog.add("LIVE", "Not sending: no clear yes after Nova read it out (${answer?.let { "\"$it\"" } ?: "no answer yet"})")
                return false
            }
            delay(100)
        }
    }

    /**
     * Works out an answer with [work]. If that takes a moment (the AI, or finding where you are for
     * the weather), Nova says [filler] ("Hmm, let me see…") meanwhile, like a person would.
     */
    private suspend fun <T> withPatience(linked: Boolean, filler: String, work: suspend () -> T): T = coroutineScope {
        val answer = async { work() }
        if (withTimeoutOrNull(PATIENCE_MS) { answer.join() } == null) say(filler, viaCallAudio = linked)
        answer.await()
    }

    /** What Nova says for [reply]. Actions she can already do are queued in [toCarryOut]. */
    private suspend fun answerFor(reply: NovaReply, toCarryOut: MutableList<Command>): String {
        val notBuilt = reply.actions.filterNot { canDo(it) || answersRightAway(it) }
        if (notBuilt.isNotEmpty()) {
            notBuilt.forEach { EventLog.add("NOVA", "Not built yet: $it") }
            return "I understood, but this test version can't do that yet."
        }
        // Pause right away, while Nova still holds the audio. Pausing after she lets go would
        // let the music start again for a moment first.
        val pause = Command.Media(MediaAction.PAUSE)
        if (pause in reply.actions) {
            MediaWatch.controllers.firstOrNull()?.transportControls?.pause()
                ?: EventLog.add("MUSIC", "No music app to pause")
        }
        toCarryOut += reply.actions.filter { canDo(it) && it != pause }
        val parts = listOf(reply.speech) + reply.actions.filter(::answersRightAway).map { answerRightAway(it) }
        return parts.filter { it.isNotBlank() }.joinToString(" ").ifEmpty { "OK." }
    }

    private fun canDo(command: Command) =
        command is Command.Call || command is Command.Volume || command is Command.PlayMusic ||
            command is Command.SetReminder || command is Command.SetTimer || command is Command.SaveNote ||
            (command is Command.Media && command.action != MediaAction.WHAT_IS_PLAYING)

    /**
     * Nova said "Playing…": a few seconds later, checks that music really plays, and says so if it doesn't,
     * instead of leaving you waiting in silence (27 Nov: "play music" twice did nothing).
     */
    private fun checkMusicStarted() {
        val askedAt = System.currentTimeMillis()
        scope.launch {
            delay(3_500)
            // A new conversation pauses the music itself, so it can't be judged then (27 Nov: that gave a
            // false "the music didn't start" right after it had).
            if (testJob?.isActive == true || conversationStartedAt > askedAt) return@launch
            if (musicPlaying()) {
                EventLog.add("MUSIC", "Music is playing")
                return@launch
            }
            delay(2_000) // a slow music app gets a little longer
            if (testJob?.isActive == true || conversationStartedAt > askedAt || musicPlaying()) return@launch
            EventLog.add("MUSIC", "Music didn't start (music apps: ${MediaWatch.controllers.joinToString { it.packageName }.ifEmpty { "none" }})")
            sayReminder("Sorry, the music didn't start. Open your music app once, and I can start it after that.")
        }
    }

    /** Says a reminder in the headset (after any conversation), with a chime first so it stands out. */
    private fun sayReminder(text: String) {
        if (!_running.value || helmet.connectedHeadsets().isEmpty()) return // the notification is enough
        scope.launch {
            testJob?.join()
            if (inPhoneCall()) return@launch
            val viaCall = wakeOnHeadset // the headset mic link is open, so speak through it
            withAudioFocus(callAudio = viaCall) {
                Beeper.beep(ToneGenerator.TONE_PROP_ACK, 300, if (viaCall) AudioManager.STREAM_VOICE_CALL else AudioManager.STREAM_MUSIC)
                delay(400)
                say(text, viaCallAudio = viaCall)
            }
        }
    }

    /** "You have 2 reminders: at 6 PM: buy fuel, and a timer with 4 minutes left." */
    private fun listReminders(): String {
        val list = Reminders.all(this)
        if (list.isEmpty()) return "You have no reminders or timers."
        val items = list.take(5).map(Reminders::describe)
        val joined = if (items.size == 1) items.single() else items.dropLast(1).joinToString(", ") + ", and " + items.last()
        return if (list.size == 1) "You have one: $joined." else "You have ${list.size}: $joined."
    }

    private fun cancelReminders(): String = when (val count = Reminders.cancelAll(this)) {
        0 -> "You don't have any reminders or timers."
        1 -> "OK, cancelled it."
        else -> "OK, cancelled all $count."
    }

    private fun answersRightAway(command: Command) =
        command == Command.TellBattery || command == Command.Media(MediaAction.WHAT_IS_PLAYING) ||
            command is Command.Weather || command == Command.ReadMessages || command is Command.Reply ||
            command == Command.ListReminders || command == Command.CancelReminders ||
            command is Command.SendText || command is Command.ShareLocation || command is Command.SendBusyReply ||
            command is Command.Navigate || command is Command.Traffic || command == Command.StopNavigation ||
            command == Command.ReadNotes || command == Command.DeleteNotes || command is Command.CancelReminder ||
            command is Command.AddEmergencyContact || command == Command.Sos || command == Command.WhoCalled ||
            command is Command.Recall || command is Command.CheckCalendar || command is Command.WebSearch

    private suspend fun answerRightAway(command: Command): String = when (command) {
        Command.TellBattery -> {
            val level = getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            "Battery is at $level percent."
        }
        is Command.Weather -> weatherReport(command.place, command.day)
        is Command.WebSearch -> searchTheWeb(command.query)
        Command.ReadMessages -> readMessages()
        is Command.Reply -> sendReply(command.text)
        is Command.SendBusyReply -> sendBusyReply(command.note)
        Command.ListReminders -> listReminders()
        is Command.SendText -> sendText(command)
        is Command.ShareLocation -> shareLocation(command)
        is Command.Navigate -> startDirections(command.place)
        Command.StopNavigation -> MediaWatcherService.stopNavigation() ?: "Okay, navigation stopped."
        is Command.Traffic -> trafficReport(command.place)
        Command.ReadNotes -> readNotes()
        Command.DeleteNotes -> {
            Notes.clear(this)
            "OK, I've deleted your notes."
        }
        is Command.CancelReminder -> {
            val gone = Reminders.cancelMatching(this, command.about)
            when (gone.size) {
                0 -> "I couldn't find a reminder about ${command.about}."
                1 -> "OK, cancelled: ${gone.single().text}."
                else -> "OK, cancelled ${gone.size} reminders."
            }
        }
        is Command.AddEmergencyContact -> addEmergencyContact(command)
        Command.Sos -> emergency()
        Command.CancelReminders -> cancelReminders()
        Command.WhoCalled -> whoCalled()
        is Command.Recall -> recall(command)
        is Command.CheckCalendar -> calendar(command)
        else -> whatIsPlaying()
    }

    /**
     * Reads new messages aloud, oldest first, a few at a time: after "Shall I read it?" all of that chat's
     * messages, otherwise personal chats before groups. What isn't read stays unread, and Nova offers to
     * read on; after the last one she offers to reply.
     */
    private suspend fun readMessages(): String {
        val live = liveSession != null
        val chat = announcedChat.also { announcedChat = null }
        val waiting = MessageInbox.unread()
        if (waiting.isEmpty()) {
            if (!MediaWatch.hasAccess(this)) return "I can't see your messages yet. Turn on notification access for Nova in Settings."
            val last = MessageInbox.current ?: return "You have no new messages."
            readingMessagesAloud = true
            return "No new messages. The last one was from ${last.from}: ${forReading(last.text, live)}"
        }
        val shown = when {
            chat != null && waiting.any { it.from == chat } -> MessageInbox.take(READ_AT_ONCE) { it.from == chat }
            waiting.any { it.group == null } -> MessageInbox.take(READ_AT_ONCE) { it.group == null }
            else -> MessageInbox.take(READ_AT_ONCE) { true }
        }
        // Banglish is turned into Bangla script (in parallel) so the Bangla voice can read it.
        val texts = coroutineScope { shown.map { m -> async { forReading(m.text, live) } }.awaitAll() }
        val parts = mutableListOf<String>()
        if (waiting.size > shown.size) parts += "You have ${waiting.size} new messages."
        var previousSender: String? = null
        shown.forEachIndexed { i, m ->
            parts += if (m.from == previousSender) texts[i] else "${m.from} says: ${texts[i]}"
            previousSender = m.from
        }
        EventLog.add("MESSAGE", "Read ${shown.size} of ${waiting.size} new messages")
        readingMessagesAloud = true
        val last = shown.last()
        MessageInbox.current = last
        messageContextAt = SystemClock.elapsedRealtime() // the busy message now goes to this message, not a missed call
        val left = MessageInbox.unread()
        val personalLeft = left.count { it.group == null }
        when {
            personalLeft > 0 && live ->
                parts += "$personalLeft more new ${if (personalLeft == 1) "message is" else "messages are"} waiting. " +
                    "(To read them, call read_messages again.)"
            personalLeft > 0 -> {
                parts += "$personalLeft more new ${if (personalLeft == 1) "message" else "messages"}. Shall I read on?"
                assistant.offerToRead()
                askedToReply = true // keep listening for the answer
            }
            else -> {
                if (left.isNotEmpty()) {
                    val groups = left.mapNotNull { it.group }.distinct()
                    parts += "Plus ${left.size} in ${if (groups.size == 1) groups.single() else "${groups.size} groups"}."
                }
                if (last.reply != null) {
                    assistant.offerToReply()
                    askedToReply = true
                    parts += if (last.group == null) "Want to reply, or shall I send your busy message?" else "Want to reply?"
                }
            }
        }
        return parts.joinToString(" ")
    }

    /**
     * A message as Nova reads it: long ones are cut short, and Banglish ("ami ashchi") becomes Bangla
     * script ("আমি আসছি") for the Bangla voice. In Gemini Live, Gemini reads Banglish itself.
     */
    private suspend fun forReading(text: String, live: Boolean): String {
        var t = text.trim().replace(Regex("\\s+"), " ")
        if (t.length > MAX_MESSAGE_CHARS) t = t.take(MAX_MESSAGE_CHARS).substringBeforeLast(' ') + "… and more"
        if (!live && banglaVoice != null && BanglaText.looksBanglish(t)) {
            val ai = brain
            val converted = ai?.let {
                withTimeoutOrNull(4_000) {
                    runCatching {
                        it.ask(listOf(ChatMessage("user", t)), BANGLISH_TO_BANGLA, allowTools = false).speech
                    }.getOrNull()
                }
            }?.trim()?.takeIf { BanglaText.hasBanglaScript(it) }
            if (converted != null) {
                EventLog.add("MESSAGE", "Banglish \"$t\" read as \"$converted\"")
                t = converted
            } else {
                EventLog.add("MESSAGE", "Couldn't turn Banglish into Bangla script, so it's read as written")
            }
        }
        return t.ensureSentence()
    }

    private fun String.ensureSentence() = trim().let { if (it.lastOrNull() in listOf('.', '!', '?', '।')) it else "$it." }

    /**
     * "Tell them I'm riding": the polite busy message ("Hello! I'm SuperNova, Talha's AI assistant…")
     * to whoever sent the message Nova just read, through its notification's reply button.
     */
    private fun sendBusyReply(note: String?, to: InMessage? = null): String {
        val target = to ?: MessageInbox.current ?: return "Who should I send it to? Ask me to read your messages first."
        if (target.reply == null) return "I can't reply to ${target.appName} messages from here."
        // A whole group doesn't need to know you're riding; only personal chats get it.
        if (target.group != null) return "That message was in the ${target.group} group, so I didn't send your busy message there."
        val text = com.supernova.brain.BusyMessage.text(NovaSettings.busyReplyTemplate(this), yourName(), note)
        return if (MessageInbox.reply(this, target, text)) {
            EventLog.add("MESSAGE", "Sent the busy message to ${target.from}: \"$text\"")
            "Done. I told ${target.sender} you're riding and will text back soon."
        } else {
            "Sorry, that didn't send. The message may have been dismissed."
        }
    }

    /** Replies to the message Nova last read, through its notification's reply button. */
    private fun sendReply(text: String, to: InMessage? = null): String {
        val target = to ?: MessageInbox.current ?: return "I don't know which message to reply to. Ask me to read your messages first."
        if (target.reply == null) return "I can't reply to ${target.appName} messages from here."
        return if (MessageInbox.reply(this, target, text)) {
            EventLog.add("MESSAGE", "Replied to ${target.from}: \"$text\"")
            "Sent to ${target.sender}."
        } else {
            "Sorry, that didn't send. The message may have been dismissed."
        }
    }

    /**
     * "Take me to Gulshan": opens Google Maps' turn-by-turn navigation, in motorbike mode, which then
     * speaks the directions in the headset and picks the fastest route by live traffic.
     */
    private fun startDirections(place: String): String {
        val uri = Uri.parse("google.navigation:q=${Uri.encode(place)}&mode=l") // l = two-wheeler
        val intent = Intent(Intent.ACTION_VIEW, uri).setPackage(MAPS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (intent.resolveActivity(packageManager) == null) return "I need Google Maps for directions. Install it from the Play Store."
        // Android only lets an app open another app from the background if it may "display over other apps".
        if (!android.provider.Settings.canDrawOverlays(this) && !RedialCatcher.appOnScreen) {
            Reminders.notifyAction(this, "Directions to $place", "Tap to start Google Maps", intent)
            return "I can't open Google Maps by myself yet. I've put a notification on your phone; tap it to start. " +
                "To let me do it hands-free, allow display over other apps in Nova's settings."
        }
        return runCatching { startActivity(intent) }.fold(
            onSuccess = {
                EventLog.add("MAPS", "Started directions to $place")
                "Starting directions to $place in Google Maps."
            },
            onFailure = {
                EventLog.add("MAPS", "Couldn't open Google Maps: ${it.message}")
                "Sorry, I couldn't open Google Maps."
            },
        )
    }

    /** "How's the traffic to Uttara?": routes with live traffic from TomTom, then an offer to start directions. */
    private suspend fun trafficReport(place: String): String {
        val key = NovaSettings.aiKey(this, NovaSettings.TRAFFIC_SERVICE)
        if (key == null) {
            assistant.offerToNavigate(place)
            askedToReply = true
            return "I can't compare routes without a free TomTom key in my settings. Google Maps can pick the fastest " +
                "route for you though. Shall I start directions to $place?"
        }
        if (!PhoneLocation.hasPermission(this)) return "I need location access to check the traffic. Allow it on Nova's home screen."
        val here = PhoneLocation.find(this) ?: return "I couldn't work out where you are right now."
        val client = TrafficClient(key)
        return try {
            val destination = withTimeoutOrNull(15_000) { client.find(place, here.latitude, here.longitude) }
                ?: return "I couldn't find $place on the map.".also { EventLog.add("TRAFFIC", client.lastProblem ?: "No answer from TomTom") }
            val routes = withTimeoutOrNull(15_000) { client.routes(here.latitude, here.longitude, destination) }.orEmpty()
            EventLog.add("TRAFFIC", "${destination.name}: ${routes.joinToString { "${it.seconds / 60} min via ${it.mainRoad}" }}")
            if (routes.isEmpty()) {
                EventLog.add("TRAFFIC", client.lastProblem ?: "No routes from TomTom")
                return "I couldn't get the traffic to $place right now."
            }
            assistant.offerToNavigate(place)
            askedToReply = true
            TrafficWords.describe(place, routes) + " Shall I start directions?"
        } catch (e: BadTrafficKey) {
            "TomTom didn't accept the traffic key. Check it in my settings."
        } catch (e: IOException) {
            "I couldn't reach the traffic service. Check your internet connection."
        }
    }

    /** Your latest notes, newest first (up to 5). */
    private fun readNotes(): String {
        val notes = Notes.all(this)
        if (notes.isEmpty()) return "You have no notes. Say: take a note, and then what to note."
        val latest = notes.takeLast(5).asReversed()
        val intro = if (notes.size == 1) "One note." else if (notes.size > 5) "You have ${notes.size} notes. The latest:" else "${notes.size} notes."
        return intro + " " + latest.joinToString(" ") { Notes.spoken(it) }
    }

    private fun addEmergencyContact(command: Command.AddEmergencyContact): String {
        val number = command.number ?: return "I couldn't find a number for ${command.contact}."
        return if (EmergencyContacts.add(this, EmergencyContact(command.contact, number))) {
            "Done. If you say emergency, I'll text ${command.contact} your location" +
                if (EmergencyContacts.all(this).size == 1) " and call them." else "."
        } else {
            "${command.contact} is already one of your emergency contacts."
        }
    }

    /**
     * "Emergency!": texts your location to every emergency contact, then calls the first one as
     * soon as the conversation lets go of the audio.
     */
    private suspend fun emergency(): String {
        val contacts = EmergencyContacts.all(this)
        if (contacts.isEmpty()) {
            return "You haven't set an emergency contact yet, so I can't alert anyone. If you need help now, call 999. " +
                "To set one, say: add, then their name, as my emergency contact."
        }
        val here = if (PhoneLocation.hasPermission(this)) PhoneLocation.find(this, waitMs = 8_000, precise = true) else null
        val link = here?.let { "https://maps.google.com/?q=%.6f,%.6f".format(Locale.US, it.latitude, it.longitude) }
        val text = "EMERGENCY: ${yourName() ?: "Your contact"} may need help (sent by their SuperNova assistant). " +
            (link?.let { "Location: $it" } ?: "Their location wasn't available.")
        val sent = contacts.filter { Sms.send(this, it.name, it.number, text) }
        EventLog.add("SOS", "Alerted ${sent.size} of ${contacts.size} emergency contacts" + if (link == null) ", without a location" else "")
        val first = contacts.first()
        val conversation = testJob
        scope.launch {
            conversation?.join() // after Nova lets go of the headset audio
            delay(500)
            val sim = PhoneSimMemory(this@NovaService).simFor(first.name) ?: if (phoneSims().needsChoice) 1 else null
            placeNovaCall(Command.Call(first.name, sim = sim, number = first.number))
        }
        val names = sent.joinToString(" and ") { it.name }
        return when {
            sent.isEmpty() -> "I couldn't send the texts. Calling ${first.name} now."
            link == null -> "I couldn't get your location, but I told $names you need help. Calling ${first.name} now."
            else -> "Sent your location to $names. Calling ${first.name} now."
        }
    }

    /** "Text Karim I'm late": an SMS, after you confirmed it. */
    private fun sendText(command: Command.SendText): String {
        val number = command.number ?: return "I couldn't find a number for ${command.contact}."
        if (!Sms.canSend(this)) return "I need permission to send texts. Allow SMS on Nova's home screen."
        return if (Sms.send(this, command.contact, number, command.text)) {
            EventLog.add("SMS", "Texted ${command.contact}")
            "Sent to ${command.contact}."
        } else {
            "Sorry, the text didn't go through."
        }
    }

    /** "Send my location to Ammu": a Google Maps link by SMS, so it works on any phone, even without internet. */
    private suspend fun shareLocation(command: Command.ShareLocation): String {
        val number = command.number ?: return "I couldn't find a number for ${command.contact}."
        if (!Sms.canSend(this)) return "I need permission to send texts. Allow SMS on Nova's home screen."
        if (!PhoneLocation.hasPermission(this)) return "I need location access first. Allow it on Nova's home screen."
        if (!PhoneLocation.isTurnedOn(this)) return "Your phone's location is turned off, so I can't tell where you are."
        val here = PhoneLocation.find(this, waitMs = 10_000, precise = true)
            ?: return "I couldn't get your location right now. Try again in a moment."
        val link = "https://maps.google.com/?q=%.6f,%.6f".format(Locale.US, here.latitude, here.longitude)
        val rough = here.accuracy > 500 || !PhoneLocation.hasPrecisePermission(this)
        val text = "Here's where I am: $link" + if (rough) " (approximate)" else ""
        if (!Sms.send(this, command.contact, number, text)) return "Sorry, the text didn't go through."
        EventLog.add("SMS", "Sent location to ${command.contact} (about ${here.accuracy.toInt()} m accurate)")
        return "Sent your location to ${command.contact}." +
            if (rough) " It's only approximate. Allow precise location for Nova to make it exact." else ""
    }

    /** A new message arrived: with a headset on, Nova tells you who it's from and offers to read it. */
    private fun onNewMessage(message: InMessage) {
        if (!_running.value || !NovaSettings.announceMessages(this)) return
        if (helmet.connectedHeadsets().isEmpty() || inPhoneCall() || testJob?.isActive == true) return
        // Busy groups would never stop: only personal chats are announced. Group messages are read on request.
        if (message.group != null) return
        val now = SystemClock.elapsedRealtime()
        // Several messages in a row from the same chat get one announcement.
        if (message.from == lastAnnounced && now - lastAnnouncedAt < 90_000) return
        lastAnnounced = message.from
        lastAnnouncedAt = now
        MessageInbox.current = message
        announcedChat = message.from
        messageContextAt = SystemClock.elapsedRealtime()
        assistant.offerToRead()
        greet(intro = "Message from ${message.from}. Shall I read it?")
    }

    // ---- Calls ----

    /** The phone's call state changed (see watchCalls): notes the ring, whether you answered, and a missed call. */
    private fun onPhoneCallState(previous: Int, state: Int) {
        when (state) {
            TelephonyManager.CALL_STATE_RINGING -> if (previous == TelephonyManager.CALL_STATE_IDLE) {
                ringingSince = System.currentTimeMillis()
                answeredThisCall = false
                ringAnnounced = false
                phoneRingingName = null
                // The number may have come just before (onRingingNumber returned early then), or comes a moment
                // later. Without it, the phone app's own call notification may still say who it is.
                CallWatch.numberSince(ringingSince - 3_000)?.let { onRingingNumber(it) }
                mainHandler.postDelayed({
                    val name = phoneRingingName
                    if (ringingSince > 0 && !ringAnnounced && name != null) announceCaller(Caller(name, null), null)
                }, 1_500)
            }
            TelephonyManager.CALL_STATE_OFFHOOK -> if (ringingSince > 0) answeredThisCall = true
            TelephonyManager.CALL_STATE_IDLE -> if (ringingSince > 0) {
                val since = ringingSince
                ringingSince = 0
                if (!answeredThisCall) onMissedPhoneCall(since)
            }
        }
    }

    /** Android told Nova the ringing number (it does with the Call log permission). */
    private fun onRingingNumber(number: String) {
        if (ringingSince == 0L || ringAnnounced) return
        scope.launch {
            val name = withContext(Dispatchers.IO) { CallWatch.nameFor(this@NovaService, number) }
            if (ringingSince > 0) announceCaller(Caller(name, number), null)
        }
    }

    private fun onCallEvent(event: CallEvent) {
        when (event) {
            is CallEvent.Ringing -> announceCaller(event.caller, event.app)
            is CallEvent.Missed -> mainHandler.postDelayed({ offerCallBack(event.call) }, 2_000) // let the app's call audio finish
            is CallEvent.PhoneRinging -> if (ringingSince > 0) phoneRingingName = event.name
        }
    }

    /**
     * "Ammu is calling", said over the ringing, into the headset only. It doesn't take the audio or touch
     * the call: the headset's button answers as usual. If Android would send her voice to the phone's own
     * speaker (it may while the phone rings), she stays quiet rather than speak from your pocket.
     */
    private fun announceCaller(caller: Caller, app: String?) {
        if (app == null) {
            if (ringAnnounced) return
            ringAnnounced = true
        }
        if (!_running.value || !NovaSettings.announceCalls(this) || helmet.connectedHeadsets().isEmpty()) return
        if (testJob?.isActive == true) return // in a conversation: the call takes over anyway
        val engine = tts?.takeIf { ttsReady } ?: return
        val ask = canAnswerByVoice(app)
        val text = if (ask) CallWords.incomingAsk(caller, app) else CallWords.incoming(caller, app)
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val route = if (Build.VERSION.SDK_INT >= 33) runCatching { audioManager.getAudioDevicesForAttributes(attributes) }.getOrNull() else null
        EventLog.add("CALL", "$text Her voice would go to: ${route?.joinToString { audioDeviceName(it) }?.ifEmpty { "nothing" } ?: "unknown"}")
        if (route != null && route.none { isBluetoothOutput(it) }) {
            EventLog.add("CALL", "Not said: it wouldn't reach the headset")
            return
        }
        engine.setAudioAttributes(attributes)
        addChat(fromNova = true, text, note = true)
        if (ask) {
            offerToAnswer(engine, text, caller, app)
        } else {
            engine.speak(Facts.forSpeech(assistant.memory, text), TextToSpeech.QUEUE_FLUSH, null, "call-${System.nanoTime()}")
        }
    }

    /**
     * Nova can ask "Should I answer?": it's on in Settings, the headset has a mic, and Android lets her take the
     * call (phone calls: the Answer phone calls permission; app calls: their notification's Answer button).
     */
    private fun canAnswerByVoice(app: String?): Boolean =
        NovaSettings.answerCallsByVoice(this) && helmet.hasMicLinkTarget() &&
            if (app == null) checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED else CallWatch.appCallRinging()

    /** A call you declined by voice (and when): its missed-call follow-up stays quiet, or offers the busy text. */
    private var declinedByVoice: CallReply? = null
    private var declinedAt = 0L

    /**
     * "Ammu is calling. Should I answer, yes or no?" over the ring, then up to 7 s of listening through the
     * headset's mic. Yes takes the call, no declines it ("no, I'm riding" then offers the busy text). Anything
     * else, or silence, leaves it ringing for the headset's button. The mic link closes before the call is
     * taken, because the call needs the headset's call audio and Android its own audio mode.
     */
    private fun offerToAnswer(engine: TextToSpeech, question: String, caller: Caller, app: String?) {
        wakeJob?.cancel()
        testJob = scope.launch {
            _talking.value = true
            try {
                withTimeoutOrNull(8_000) { speak(engine, Facts.forSpeech(assistant.memory, question)) }
                if (!stillRinging(app)) return@launch
                withContext(Dispatchers.IO) { wakeListener?.stop() }
                wakeOnHeadset = false
                if (!helmet.openMicLink()) {
                    EventLog.add("CALL", "The headset's mic link didn't open while it rang, so the headset's button answers")
                    return@launch
                }
                val guesses = try {
                    delay(SPEECH_TAIL_MS)
                    EventLog.add("CALL", "Listening for yes or no through the headset")
                    // Stops at once if the call is answered with the button, or stops ringing.
                    coroutineScope {
                        val listening = async { withTimeoutOrNull(7_000) { listenOnce(null) }.orEmpty() }
                        val watch = launch {
                            while (stillRinging(app)) delay(200)
                            listening.cancel()
                        }
                        runCatching { listening.await() }.getOrDefault(emptyList()).also { watch.cancel() }
                    }
                } finally {
                    helmet.closeMicLink()
                }
                val reply = CallReplies.fromGuesses(guesses)
                EventLog.add(
                    "CALL",
                    "Heard ${guesses.firstOrNull()?.let { "\"$it\"" } ?: "nothing"}" +
                        (if (guesses.size > 1) " (or: ${guesses.drop(1).joinToString(" | ")})" else "") +
                        ": ${reply?.name?.lowercase() ?: "no clear yes or no, so it rings on"}",
                )
                if (reply == null) return@launch
                addChat(fromNova = false, guesses.first())
                if (!stillRinging(app)) {
                    EventLog.add("CALL", "It stopped ringing before the answer")
                    return@launch
                }
                when (reply) {
                    CallReply.ANSWER -> takeCall(app)
                    CallReply.DECLINE, CallReply.DECLINE_BUSY -> declineCall(app, caller, busy = reply == CallReply.DECLINE_BUSY)
                }
            } finally {
                _talking.value = false
                testJob = null
                updateWakeListening()
            }
        }
    }

    private fun stillRinging(app: String?): Boolean =
        if (app == null) ringingSince > 0 && callState == TelephonyManager.CALL_STATE_RINGING else CallWatch.appCallRinging()

    private fun takeCall(app: String?) {
        if (app != null) {
            EventLog.add("CALL", if (CallWatch.pressAppCallButton(answer = true)) "Answered the $app call" else "Couldn't press the $app call's Answer button")
            return
        }
        if (checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) != PackageManager.PERMISSION_GRANTED) return
        try {
            // Deprecated in favour of being the phone app, but still how any other app takes a ringing call.
            @Suppress("DEPRECATION")
            getSystemService(TelecomManager::class.java).acceptRingingCall()
            EventLog.add("CALL", "Answered the call")
        } catch (e: SecurityException) {
            EventLog.add("CALL", "Couldn't answer the call: ${e.message}")
        }
    }

    private fun declineCall(app: String?, caller: Caller, busy: Boolean) {
        declinedByVoice = if (busy) CallReply.DECLINE_BUSY else CallReply.DECLINE
        declinedAt = SystemClock.elapsedRealtime()
        if (app != null) {
            val pressed = CallWatch.pressAppCallButton(answer = false)
            EventLog.add("CALL", if (pressed) "Declined the $app call" else "Couldn't press the $app call's Decline button")
            // An app call leaves no call log entry to follow up from, so the busy text is offered from here.
            if (pressed && busy) mainHandler.postDelayed({ offerBusyText(MissedCall(caller, LocalDateTime.now(), app)) }, 2_000)
            return
        }
        if (checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) != PackageManager.PERMISSION_GRANTED) return
        val ended = try {
            @Suppress("DEPRECATION")
            getSystemService(TelecomManager::class.java).endCall()
        } catch (e: SecurityException) {
            EventLog.add("CALL", "Couldn't decline the call: ${e.message}")
            false
        }
        // When it stops ringing, the missed-call follow-up (offerCallBack) sees it was declined.
        EventLog.add("CALL", if (ended) "Declined the call" else "Android didn't decline the call")
    }

    /** After "no, I'm riding": the busy text for the caller, read out and sent only after a clear yes. */
    private fun offerBusyText(missed: MissedCall) {
        lastMissed = missed
        callContextAt = SystemClock.elapsedRealtime()
        if (!_running.value || helmet.connectedHeadsets().isEmpty() || inPhoneCall() || testJob?.isActive == true) return
        greet(intro = assistant.busyTextFor(missed.caller).speech)
    }

    private fun isBluetoothOutput(device: AudioDeviceInfo) =
        device.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || device.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
            device.type == AudioDeviceInfo.TYPE_BLE_HEADSET || device.type == AudioDeviceInfo.TYPE_BLE_SPEAKER

    /** A phone call rang and stopped without being answered: who it was comes from the call log. */
    private fun onMissedPhoneCall(since: Long) {
        val number = CallWatch.numberSince(since - 3_000) // this call's number, never the one before
        scope.launch {
            delay(2_000) // the phone app writes the call log, and the headset's call audio winds down
            val fromLog = withContext(Dispatchers.IO) {
                EventLog.add("CALL", "A call wasn't answered (${CallWatch.describeNewest(this@NovaService)})")
                CallWatch.missedSince(this@NovaService, since - 5_000, limit = 3).firstOrNull { it.app == null }
            }
            val missed = fromLog
                ?: number?.let { MissedCall(Caller(withContext(Dispatchers.IO) { CallWatch.nameFor(this@NovaService, it) }, it), LocalDateTime.now()) }
                ?: phoneRingingName?.let { MissedCall(Caller(it, null), LocalDateTime.now()) }
            if (missed == null) {
                EventLog.add("CALL", "Don't know who it was: no call log entry and no number")
                return@launch
            }
            offerCallBack(missed)
        }
    }

    /**
     * "You missed a call from Ammu. Call back, or send your busy message?" while a headset is connected,
     * like a new message. Otherwise it's only remembered, for "who called?" and "call them back".
     */
    private fun offerCallBack(missed: MissedCall) {
        lastMissed = missed
        callContextAt = SystemClock.elapsedRealtime()
        val declined = declinedByVoice?.takeIf { SystemClock.elapsedRealtime() - declinedAt < 60_000 }
        declinedByVoice = null
        if (declined != null) {
            // You said no to it a moment ago: no "you missed a call", just the busy text if you asked for it.
            EventLog.add("CALL", "Declined by voice: a ${missed.app ?: "phone"} call from ${missed.caller.spoken}")
            if (declined == CallReply.DECLINE_BUSY) offerBusyText(missed)
            return
        }
        EventLog.add("CALL", "Missed a ${missed.app ?: "phone"} call from ${missed.caller.spoken}")
        if (!_running.value || !NovaSettings.announceCalls(this)) return
        if (helmet.connectedHeadsets().isEmpty() || inPhoneCall() || testJob?.isActive == true) return
        if (missed.caller.name == null && missed.caller.number == null) {
            sayReminder(CallWords.missed(missed)) // a private number: nothing to offer
            return
        }
        assistant.offerCallBack(missed)
        greet(intro = CallWords.missed(missed))
    }

    /** The call you missed last, if it was in the last 12 hours: for "call them back". */
    private fun recentMissedCall(): MissedCall? {
        lastMissed?.takeIf { it.at.isAfter(LocalDateTime.now().minusHours(12)) }?.let { return it }
        return CallWatch.missedSince(this, System.currentTimeMillis() - 12 * 60 * 60_000L, limit = 1).firstOrNull()
    }

    /**
     * After Nova told you about a missed call, and not about a message since, your busy message goes to
     * that caller (by SMS), for half an hour. Otherwise it replies to the message.
     */
    private fun busyCaller(): Caller? {
        val missed = lastMissed ?: return null
        val now = SystemClock.elapsedRealtime()
        return missed.caller.takeIf { callContextAt > messageContextAt && now - callContextAt < 30 * 60_000L }
    }

    /** "Who called?": missed and declined calls from the last day. */
    private suspend fun whoCalled(): String {
        val calls = withContext(Dispatchers.IO) { CallWatch.missedSince(this@NovaService, System.currentTimeMillis() - 24 * 60 * 60_000L) }
        if (calls.isEmpty()) {
            return if (CallWatch.hasCallLog(this)) "No missed calls in the last day." else "I can't see your calls yet. Allow the call log on Nova's home screen."
        }
        lastMissed = calls.first() // so "call them back" or "send the busy message" goes to the latest
        callContextAt = SystemClock.elapsedRealtime()
        return CallWords.summary(calls, LocalDateTime.now())
    }

    /** Your busy message by SMS to [caller] (for Live): to the number they called from, or theirs in your contacts. */
    private fun busySmsFor(caller: Caller, note: String?): Command.SendText? {
        val text = com.supernova.brain.BusyMessage.forCall(NovaSettings.busyReplyTemplate(this), yourName(), note)
        caller.number?.let { return Command.SendText(caller.name ?: caller.spoken, text, it) }
        val name = caller.name ?: return null
        val match = com.supernova.brain.ContactMatcher(contacts).find(name) as? com.supernova.brain.ContactMatch.One ?: return null
        return Command.SendText(match.contact.name, text, match.contact.number)
    }

    /** Today's weather where you are, or in the place you named, from Open-Meteo (free, no key). */
    private suspend fun weatherReport(place: String?, day: String? = null): String = try {
        withTimeoutOrNull(15_000) { lookUpWeather(place, day) } ?: NO_WEATHER
    } catch (e: IOException) {
        EventLog.add("WEATHER", "Couldn't reach the weather service: ${e.message}")
        "I couldn't reach the weather service. Check your internet connection."
    }

    /** Now and today, or [day]'s forecast ("tomorrow", "friday", "week"): see WeatherWords.forDay. */
    private suspend fun lookUpWeather(place: String?, day: String?): String {
        val today = LocalDate.now()
        if (place != null) {
            val found = weather.findPlace(place) ?: return "Sorry, I couldn't find a place called $place."
            val forecast = weather.forecast(found.latitude, found.longitude) ?: return NO_WEATHER
            EventLog.add("WEATHER", "${found.name}${day?.let { ", for $it" } ?: ""}: ${forecast.copy(days = emptyList())}, ${forecast.days.size} days")
            return WeatherWords.forDay(forecast, day, today, found.name)
        }
        if (!PhoneLocation.hasPermission(this)) {
            EventLog.add("WEATHER", "No location permission")
            return "I need location access to check the weather here. Allow it on Nova's home screen, " +
                "or ask for a place, like weather in Dhaka."
        }
        if (!PhoneLocation.isTurnedOn(this)) {
            return "Your phone's location is turned off. Turn it on, or ask for a place, like weather in Dhaka."
        }
        val here = PhoneLocation.find(this)
            ?: return "I couldn't work out where you are. Try asking for a place, like weather in Dhaka."
        EventLog.add(
            "WEATHER",
            "Location from ${here.provider}, about ${here.accuracy.toInt()} m accurate, ${PhoneLocation.ageMinutes(here)} min old",
        )
        // Rounded to about a kilometre: plenty for the weather, and the service doesn't need more.
        val forecast = weather.forecast(round2(here.latitude), round2(here.longitude)) ?: return NO_WEATHER
        EventLog.add("WEATHER", "Here${day?.let { ", for $it" } ?: ""}: ${forecast.copy(days = emptyList())}, ${forecast.days.size} days")
        return WeatherWords.forDay(forecast, day, today)
    }

    private fun round2(value: Double) = Math.round(value * 100) / 100.0

    private val webSearch by lazy { WebSearch() }

    /** "Search for …", or a question the AI can't answer: Groq's web search, read out as it came. */
    private suspend fun searchTheWeb(query: String): String {
        val started = SystemClock.elapsedRealtime()
        // Where the phone is (its network's country), so "petrol price" is about here.
        val country = runCatching { getSystemService(TelephonyManager::class.java).networkCountryIso }.getOrNull()
            ?.takeIf { it.length == 2 }
            ?.let { Locale("", it.uppercase(Locale.ROOT)).getDisplayCountry(Locale.ENGLISH) }
        val result = webSearch.answer(query, NovaSettings.aiKey(this, "Groq"), LocalDate.now(), country)
        val took = SystemClock.elapsedRealtime() - started
        return when (result) {
            is WebSearch.Result.Found -> result.answer.also {
                EventLog.add("SEARCH", "\"$query\": found in $took ms (${it.length} characters)")
            }
            is WebSearch.Result.Failed -> result.say.also {
                EventLog.add("SEARCH", "\"$query\": ${result.forLog} ($took ms)")
            }
        }
    }

    private fun whatIsPlaying(): String {
        val metadata = MediaWatch.controllers.firstOrNull()?.metadata ?: return "Nothing is playing right now."
        val title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE)?.let(::tidyTitle)
            ?: return "I can't tell which song this is."
        val artist = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?.takeIf { it.isNotBlank() && !it.contains("unknown", ignoreCase = true) }
        return if (artist != null) "This is $title by $artist." else "This is $title."
    }

    /** Song titles are often file names: "My_Song_[Official_Video](256k)" becomes "My Song". */
    private fun tidyTitle(raw: String): String =
        raw.replace('_', ' ').replace(Regex("\\[[^\\]]*\\]|\\([^)]*\\)"), "").replace(Regex("\\s+"), " ").trim()

    private suspend fun carryOut(command: Command) {
        when (command) {
            is Command.Call -> placeNovaCall(command)
            is Command.Volume -> repeat(2) {
                audioManager.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    if (command.up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
                    0,
                )
            }
            is Command.Media, is Command.PlayMusic -> {
                delay(700) // let the music app come back from Nova's pause before telling it what to do
                val controller = MediaWatch.controllers.firstOrNull()
                if (controller == null) {
                    // No music app is open: press the media key, so Android wakes up the last music app.
                    val key = when (command) {
                        Command.Media(MediaAction.PAUSE) -> KeyEvent.KEYCODE_MEDIA_PAUSE
                        Command.Media(MediaAction.NEXT) -> KeyEvent.KEYCODE_MEDIA_NEXT
                        Command.Media(MediaAction.PREVIOUS) -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
                        else -> KeyEvent.KEYCODE_MEDIA_PLAY
                    }
                    audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
                    audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
                    EventLog.add("MUSIC", "No music app was open, so I pressed ${KeyEvent.keyCodeToString(key)} for the last one")
                    if (key == KeyEvent.KEYCODE_MEDIA_PLAY) checkMusicStarted()
                    return
                }
                val controls = controller.transportControls
                when {
                    command is Command.PlayMusic -> controls.playFromSearch(command.query, Bundle())
                    command == Command.Media(MediaAction.PLAY) -> controls.play()
                    command == Command.Media(MediaAction.PAUSE) -> controls.pause()
                    command == Command.Media(MediaAction.NEXT) -> controls.skipToNext()
                    command == Command.Media(MediaAction.PREVIOUS) -> controls.skipToPrevious()
                    command == Command.Media(MediaAction.RESTART) -> {
                        controls.seekTo(0)
                        controls.play()
                    }
                }
                EventLog.add("MUSIC", "Sent $command to ${controller.packageName}")
                if (command is Command.PlayMusic || command == Command.Media(MediaAction.PLAY)) checkMusicStarted()
            }
            is Command.SetReminder -> {
                val at = when (val time = command.time) {
                    is ReminderTime.InMinutes -> System.currentTimeMillis() + time.minutes * 60_000L
                    is ReminderTime.At -> reminderMillis(time.hour, time.minute, time.dayOffset)
                    is ReminderTime.AtClock -> reminderMillis(time.hour, time.minute, 0) // the brain resolves these first
                }
                Reminders.add(this, at, command.text, timer = false)
            }
            is Command.SaveNote -> Notes.add(this, command.text)
            is Command.SetTimer -> Reminders.add(
                this,
                System.currentTimeMillis() + command.minutes * 60_000L,
                "Your ${command.minutes} minute timer is done.",
                timer = true,
            )
            else -> Unit
        }
    }

    @SuppressLint("MissingPermission") // checked below
    private fun placeNovaCall(call: Command.Call) {
        val number = call.number ?: return
        if (checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            EventLog.add("CALL", "Needs the Phone permission")
            return
        }
        val telecom = getSystemService(TelecomManager::class.java)
        val extras = Bundle()
        call.sim?.let { sim ->
            val account = simAccount(telecom, sim)
            if (account != null) {
                extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, account)
                EventLog.add("CALL", "Using SIM $sim")
            } else {
                EventLog.add("CALL", "SIM $sim not found, so Android chooses")
            }
        }
        RedialCatcher.markOwnCall()
        try {
            telecom.placeCall(Uri.fromParts("tel", number, null), extras)
            EventLog.add("CALL", "Nova is calling ${call.contact}")
        } catch (e: SecurityException) {
            EventLog.add("CALL", "Android blocked the call: ${e.message}")
        }
    }

    /**
     * The phone account for SIM slot [sim] (1 or 2), matched by its subscription. This avoids
     * TelecomManager.getPhoneAccount, which needs an extra permission on Samsung phones.
     */
    @SuppressLint("MissingPermission") // READ_PHONE_STATE is granted in Setup
    private fun simAccount(telecom: TelecomManager, sim: Int): PhoneAccountHandle? {
        val accounts = runCatching { telecom.callCapablePhoneAccounts }.getOrDefault(emptyList())
        val subscriptionId = runCatching {
            getSystemService(SubscriptionManager::class.java).getActiveSubscriptionInfoForSimSlotIndex(sim - 1)?.subscriptionId
        }.getOrNull()
        return accounts.firstOrNull { subscriptionId != null && it.id == subscriptionId.toString() }
            ?: accounts.getOrNull(sim - 1)
    }

    /** The phone's SIM cards, so Nova can ask which one to use when the phone has no default. */
    @SuppressLint("MissingPermission") // READ_PHONE_STATE is granted in Setup
    /** The SIM your call history points to for [number] (see CallWatch.usualSim), so Nova needn't ask. */
    private fun simFromHistory(number: String?): Int? {
        val telecom = getSystemService(TelecomManager::class.java)
        val slotOf = mutableMapOf<String, Int>()
        for (slot in 1..2) {
            simAccount(telecom, slot)?.id?.let { slotOf[it] = slot }
            runCatching { getSystemService(SubscriptionManager::class.java).getActiveSubscriptionInfoForSimSlotIndex(slot - 1) }
                .getOrNull()?.let { info ->
                    slotOf[info.subscriptionId.toString()] = slot
                    info.iccId?.takeIf { it.isNotBlank() }?.let { slotOf[it] = slot }
                }
        }
        val guess = CallWatch.usualSim(this, number, slotOf) ?: return null
        EventLog.add("CALL", "Using SIM ${guess.sim} without asking: ${guess.why}")
        return guess.sim
    }

    private fun phoneSims(): Sims {
        val active = runCatching { getSystemService(SubscriptionManager::class.java).activeSubscriptionInfoList }
            .getOrNull().orEmpty().sortedBy { it.simSlotIndex }
        val names = active.map { info ->
            info.displayName?.toString()?.takeIf { it.isNotBlank() }
                ?: info.carrierName?.toString()
                ?: "SIM ${info.simSlotIndex + 1}"
        }
        val defaultId = SubscriptionManager.getDefaultVoiceSubscriptionId()
        val default = active.indexOfFirst { it.subscriptionId == defaultId }.takeIf { it >= 0 }?.plus(1)
        return Sims(names, default)
    }

    /** Keeps music apps paused while [block] runs, then lets them continue. */
    private suspend fun withAudioFocus(callAudio: Boolean, block: suspend () -> Unit) {
        val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(speechAttributes(callAudio))
            .build()
        val granted = audioManager.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        EventLog.add("VOICE", if (granted) "Music paused" else "Music apps didn't pause")
        try {
            block()
        } finally {
            audioManager.abandonAudioFocusRequest(focus)
        }
    }

    private fun speechAttributes(callAudio: Boolean): AudioAttributes = AudioAttributes.Builder()
        .setUsage(if (callAudio) AudioAttributes.USAGE_VOICE_COMMUNICATION else AudioAttributes.USAGE_ASSISTANT)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    /** Says [text] with the voice engine; through the headset's call audio when the mic link is open. */
    private suspend fun say(text: String, viaCallAudio: Boolean = false, via: String? = null) {
        if (!ttsReady) withTimeoutOrNull(4_000) { ttsStarted.await() } // just after Nova mode starts
        val engine = tts
        if (engine == null || !ttsReady) {
            EventLog.add("VOICE", "The voice engine isn't ready yet")
            return
        }
        engine.setAudioAttributes(speechAttributes(viaCallAudio))
        EventLog.add("VOICE", "Saying: $text")
        addChat(fromNova = true, text, via, fromInbox = takeInboxFlag())
        // Words you taught her to say differently ("Rafi is pronounced Raafee"); the chat shows the normal spelling.
        val spoken = Facts.forSpeech(assistant.memory, text)
        val finished = withTimeoutOrNull(20_000) { speak(engine, spoken) } ?: false
        if (!finished) EventLog.add("VOICE", "The voice didn't finish speaking")
    }

    /**
     * Speaks [text]; Bangla parts (a Bangla message, or Banglish turned into Bangla script) with the
     * Bangla voice and the rest with Nova's own. Each part is queued with its voice, and this returns
     * when the last one is done.
     */
    private suspend fun speak(engine: TextToSpeech, text: String): Boolean = suspendCancellableCoroutine { cont ->
        val bangla = banglaVoice
        val english = engine.voice
        val parts = if (bangla != null && english != null) BanglaText.split(text) else listOf(BanglaText.Part(text, false))
        val switching = parts.any { it.bangla }
        val stamp = System.nanoTime()
        val ids = parts.indices.map { "lab-$stamp-$it" }
        val lastId = ids.last()
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = VoiceLevel.heard(0.35f)

            // Each word as it's spoken: her mark pulses with it (the voice engine gives no loudness).
            override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) =
                VoiceLevel.heard(0.45f + 0.35f * Random.nextFloat())

            override fun onDone(utteranceId: String?) {
                if (utteranceId == lastId && cont.isActive) cont.resume(true)
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                if (utteranceId in ids && cont.isActive) cont.resume(false)
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                if (utteranceId in ids && cont.isActive) cont.resume(false)
            }
        })
        parts.forEachIndexed { i, part ->
            // The voice is taken when each part is queued, so switching between parts is safe.
            if (switching) engine.voice = if (part.bangla) bangla else english
            engine.speak(part.text, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, ids[i])
        }
        if (switching) engine.voice = english
    }

    @SuppressLint("MissingPermission") // checked just below
    private fun testCall(number: String?) {
        if (number.isNullOrBlank()) {
            EventLog.add("CALL", "Type a phone number first")
            return
        }
        if (checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            EventLog.add("CALL", "Needs the Phone permission")
            return
        }
        try {
            RedialCatcher.markOwnCall()
            getSystemService(TelecomManager::class.java).placeCall(Uri.fromParts("tel", number.trim(), null), Bundle())
            EventLog.add("CALL", "Asked Android to call $number")
        } catch (e: SecurityException) {
            EventLog.add("CALL", "Android blocked the call: ${e.message}")
        }
    }

    /**
     * Android sends headset buttons to the app that played audio most recently. Playing a short
     * sound makes this app that app, until your music app starts playing again.
     */
    private fun takeMediaButtons() {
        if (mediaSession == null) setUpMediaSession()
        mediaSession?.isActive = true
        Beeper.beep(ToneGenerator.TONE_PROP_PROMPT, 150)
        EventLog.add(
            "BUTTON",
            "Button presses now come to this app (until your music app plays again). Press your headset buttons.",
        )
    }

    private fun fileTime(): String = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
}
