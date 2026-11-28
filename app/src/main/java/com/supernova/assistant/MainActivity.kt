package com.supernova.assistant

import android.Manifest
import android.annotation.SuppressLint
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.supernova.assistant.core.EventLog
import com.supernova.assistant.core.MediaWatch
import com.supernova.assistant.core.MediaWatcherService
import com.supernova.assistant.core.NovaService
import com.supernova.assistant.core.NovaSettings
import com.supernova.assistant.core.PhoneSimMemory
import com.supernova.assistant.core.RedialCatcher
import com.supernova.assistant.core.Report
import com.supernova.assistant.ui.ChatScreen
import com.supernova.assistant.ui.DiagnosticsScreen
import com.supernova.assistant.ui.HomeScreen
import com.supernova.assistant.ui.NovaActions
import com.supernova.assistant.ui.NovaTheme
import com.supernova.assistant.ui.SettingsPage
import com.supernova.assistant.ui.SettingsScreen
import com.supernova.assistant.ui.SetupStatus
import com.supernova.assistant.ui.VoiceChoice
import com.supernova.assistant.core.NovaVoice
import com.supernova.assistant.core.PhoneMemory
import com.supernova.assistant.core.EmergencyContacts
import android.speech.tts.TextToSpeech
import com.supernova.brain.ai.ChatMessage
import com.supernova.brain.ai.LlmBrain
import com.supernova.brain.ai.ProviderPool
import com.supernova.brain.traffic.BadTrafficKey
import com.supernova.brain.traffic.TrafficClient
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private enum class Screen { HOME, SETTINGS, DIAGNOSTICS, CHAT }

    /** Bumped on every resume and setting change, so the screens re-read the setup status. */
    private val refreshCount = mutableIntStateOf(0)

    private val wantedPermissions: Array<String> = buildList {
        add(Manifest.permission.RECORD_AUDIO)
        add(Manifest.permission.CALL_PHONE)
        add(Manifest.permission.READ_PHONE_STATE)
        add(Manifest.permission.READ_CONTACTS)
        add(Manifest.permission.BLUETOOTH_CONNECT)
        add(Manifest.permission.ACCESS_COARSE_LOCATION) // for the weather
        add(Manifest.permission.ACCESS_FINE_LOCATION) // for sharing where you are (approximate is fine too)
        add(Manifest.permission.SEND_SMS) // for texting and sharing your location
        add(Manifest.permission.READ_CALL_LOG) // who's calling, missed calls, "call them back"
        add(Manifest.permission.ANSWER_PHONE_CALLS) // "Should I answer?": taking or declining a ringing call by voice
        add(Manifest.permission.READ_CALENDAR) // "what's on today?", and your next event in the ride briefing
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }.toTypedArray()

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
            val denied = results.filterValues { granted -> !granted }.keys.map { it.substringAfterLast('.') }
            EventLog.add("ACCESS", if (denied.isEmpty()) "All permissions granted" else "Not granted: ${denied.joinToString()}")
            NovaService.refreshForeground()
            refresh()
        }

    private val redialRoleLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            EventLog.add(
                "ACCESS",
                if (redialCatcherAllowed()) "Redial can now wake Nova" else "Call redirection wasn't allowed",
            )
            refresh()
        }

    /** A voice engine of the app's own, so Settings can list voices and play samples of them. */
    private var previewTts: TextToSpeech? = null
    private var previewReady = false

    override fun onDestroy() {
        previewTts?.shutdown()
        previewTts = null
        getSystemService(AudioManager::class.java).unregisterAudioDeviceCallback(headsetWatcher)
        super.onDestroy()
    }

    /** (Re)starts the app's own voice engine, the one Nova uses, for the voice list and samples. */
    private fun startPreviewVoice(sayHello: Boolean = false) {
        previewTts?.shutdown()
        previewReady = false
        var preview: TextToSpeech? = null
        preview = TextToSpeech(this, { status ->
            previewReady = status == TextToSpeech.SUCCESS
            if (previewReady && sayHello) {
                preview?.let { NovaVoice.apply(this, it) }
                preview?.speak(NovaVoice.SAMPLE, TextToSpeech.QUEUE_FLUSH, null, "voice-sample")
            }
            refresh()
        }, NovaVoice.engine(this))
        previewTts = preview
        refresh()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startPreviewVoice()
        enableEdgeToEdge()
        val actions = NovaActions(
            requestPermissions = { permissionLauncher.launch(wantedPermissions) },
            openNotificationAccess = ::openNotificationAccess,
            openBatterySettings = ::openBatterySettings,
            startNova = ::startNova,
            stopNova = { NovaService.stop(this) },
            talk = ::talkToNova,
            allowRedialCatcher = ::requestRedialCatcher,
            setWakeWord = { on ->
                NovaSettings.setWakeWord(this, on)
                NovaService.refreshWakeWord()
                refresh()
            },
            setHeadsetWake = { on ->
                NovaSettings.setHeadsetWake(this, on)
                NovaService.refreshWakeWord()
                refresh()
            },
            setKeepHeadsetDuringMusic = { on ->
                NovaSettings.setKeepHeadsetDuringMusic(this, on)
                NovaService.refreshWakeWord()
                refresh()
            },
            setSleepWithoutHeadset = { on ->
                NovaSettings.setSleepWithoutHeadset(this, on)
                NovaService.refreshWakeWord()
                refresh()
            },
            chooseVoice = { name ->
                NovaSettings.setVoiceName(this, name)
                NovaService.refreshVoice()
                previewTts?.let { preview ->
                    NovaVoice.apply(this, preview)
                    preview.speak(NovaVoice.SAMPLE, TextToSpeech.QUEUE_FLUSH, null, "voice-sample")
                }
                refresh()
            },
            getMoreVoices = {
                val google = Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).setPackage(NovaVoice.GOOGLE_ENGINE)
                runCatching { startActivity(google) }
                    .recoverCatching { startActivity(Intent("com.android.settings.TTS_SETTINGS")) }
                    .onFailure { EventLog.add("VOICE", "Couldn't open the voice downloads: ${it.message}") }
            },
            forgetFact = { fact ->
                PhoneMemory(this).forget(fact)
                refresh()
            },
            removeEmergencyContact = { name ->
                EmergencyContacts.remove(this, name)
                refresh()
            },
            allowOverOtherApps = {
                runCatching {
                    startActivity(Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                }
            },
            forgetAllFacts = {
                PhoneMemory(this).forgetAll()
                EventLog.add("MEMORY", "Forgot everything")
                refresh()
            },
            clearDiary = {
                com.supernova.assistant.core.DiaryStore.clear()
                EventLog.add("DIARY", "Diary cleared")
                refresh()
            },
            sendChat = { text -> NovaService.type(this, text) },
            clearChat = {
                com.supernova.assistant.core.ChatHistory.clear()
                EventLog.add("CHAT", "Conversation history cleared")
            },
            setLiveVoice = { on ->
                NovaSettings.setLiveVoice(this, on)
                refresh()
            },
            chooseLiveVoice = { name ->
                NovaSettings.setLiveVoiceName(this, name)
                refresh()
            },
            saveBusyReply = { text ->
                NovaSettings.setBusyReplyTemplate(this, text?.takeIf { it.trim() != com.supernova.brain.BusyMessage.DEFAULT_TEMPLATE })
                refresh()
            },
            setAnnounceMessages = { on ->
                NovaSettings.setAnnounceMessages(this, on)
                refresh()
            },
            setAnnounceCalls = { on ->
                NovaSettings.setAnnounceCalls(this, on)
                refresh()
            },
            setRideBriefing = { on ->
                NovaSettings.setRideBriefing(this, on)
                refresh()
            },
            setHeadsUps = { on ->
                NovaSettings.setHeadsUps(this, on)
                refresh()
            },
            setRideRecorder = { on ->
                NovaSettings.setRideRecorder(this, on)
                NovaService.refreshRideRecorder()
                refresh()
            },
            setOnScreen = { on ->
                NovaSettings.setOnScreen(this, on)
                refresh()
            },
            chooseVoiceStyle = { style ->
                NovaSettings.setVoiceStyle(this, style)
                NovaService.refreshVoice()
                previewTts?.let { preview ->
                    NovaVoice.apply(this, preview)
                    preview.speak(NovaVoice.SAMPLE, TextToSpeech.QUEUE_FLUSH, null, "voice-sample")
                }
                refresh()
            },
            setFullGreeting = { on ->
                NovaSettings.setFullGreeting(this, on)
                refresh()
            },
            forgetSims = {
                PhoneSimMemory.forgetAll(this)
                EventLog.add("CALL", "Forgot the SIM chosen for each contact")
            },
            saveAiKey = { service, key ->
                NovaSettings.setAiKey(this, service, key)
                NovaService.refreshAi()
                refresh()
            },
            testAi = ::testAi,
            runTest = { test, number -> NovaService.runTest(this, test, number) },
            musicPrevious = { music("previous") },
            musicPlayPause = { music("play/pause") },
            musicNext = { music("next") },
            setAnswerCallsByVoice = { on ->
                NovaSettings.setAnswerCallsByVoice(this, on)
                if (on && checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) != PackageManager.PERMISSION_GRANTED) {
                    permissionLauncher.launch(wantedPermissions)
                }
                refresh()
            },
            sendReport = ::sendReport,
        )
        setContent {
            val tick = refreshCount.intValue
            val status = remember(tick) { setupStatus() }
            val running by NovaService.running.collectAsState()
            val talking by NovaService.talking.collectAsState()
            val thinking by NovaService.thinking.collectAsState()
            val chat by NovaService.chat.collectAsState()
            var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
            var settingsPage by rememberSaveable { mutableStateOf<SettingsPage?>(null) }
            // A settings page opened straight from the home screen goes back there, not to the list.
            var pageFromHome by rememberSaveable { mutableStateOf(false) }
            fun openSettingsPage(page: SettingsPage?) {
                if (page == null && pageFromHome) {
                    screen = Screen.HOME
                    pageFromHome = false
                }
                settingsPage = page
            }
            BackHandler(enabled = screen != Screen.HOME) {
                when {
                    screen == Screen.SETTINGS && settingsPage != null -> openSettingsPage(null)
                    screen == Screen.DIAGNOSTICS -> screen = Screen.SETTINGS
                    else -> {
                        if (screen == Screen.CHAT) refresh()
                        screen = Screen.HOME
                    }
                }
            }
            NovaTheme {
                when (screen) {
                    Screen.HOME -> HomeScreen(
                        status,
                        running = running,
                        talking = talking,
                        chat = chat,
                        actions = actions,
                        onOpenSettings = { page ->
                            settingsPage = page
                            pageFromHome = page != null
                            screen = Screen.SETTINGS
                        },
                        onOpenChat = { screen = Screen.CHAT },
                    )
                    // Back from the chat refreshes the screens, so new memories show in Settings.
                    Screen.CHAT -> ChatScreen(chat, thinking, actions, onBack = { screen = Screen.HOME; refresh() })
                    Screen.SETTINGS -> SettingsScreen(
                        status,
                        chatLines = chat.size,
                        actions = actions,
                        page = settingsPage,
                        onPage = ::openSettingsPage,
                        onBack = { screen = Screen.HOME },
                        onOpenDiagnostics = { screen = Screen.DIAGNOSTICS },
                    )
                    Screen.DIAGNOSTICS -> {
                        val log by EventLog.entries.collectAsState()
                        DiagnosticsScreen(running, log, actions, onBack = { screen = Screen.SETTINGS })
                    }
                }
            }
        }
        // The home screen shows whether your headset is connected: keep that current while the app is open.
        getSystemService(AudioManager::class.java).registerAudioDeviceCallback(headsetWatcher, null)
    }

    private val headsetWatcher = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) = refresh()
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) = refresh()
    }

    /** The Bluetooth headsets connected now (helmet, earbuds), by name. */
    private fun connectedHeadsets(): List<String> =
        getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .filter {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
            }
            .map { it.productName.toString().trim().ifEmpty { "Headset" } }
            .distinct()

    override fun onResume() {
        super.onResume()
        RedialCatcher.appOnScreen = true
        NovaService.setAppOnScreen(true) // her home screen shows the supernova: no floating one on top
        refresh()
        MediaWatch.start(applicationContext)
        NovaService.refreshForeground() // location may have been allowed in Android's settings
        if (NovaService.micBlocked) {
            // Started after a restart without the mic: starting again while the app is open gives it back.
            NovaService.stop(this, keepOn = true)
            window.decorView.postDelayed({ NovaService.start(this) }, 1_000)
            getSystemService(android.app.NotificationManager::class.java).cancel(2)
        }
    }

    override fun onPause() {
        RedialCatcher.appOnScreen = false
        NovaService.setAppOnScreen(false)
        super.onPause()
    }

    private fun refresh() {
        refreshCount.intValue++
    }

    private fun setupStatus() = SetupStatus(
        missingPermissions = wantedPermissions
            .filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
            .filter { it != Manifest.permission.ACCESS_FINE_LOCATION } // choosing "approximate" is fine
            .map(::permissionName)
            .distinct(),
        notificationAccess = MediaWatch.hasAccess(this),
        batteryUnrestricted = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName),
        redialCatcher = redialCatcherAllowed(),
        fullGreeting = NovaSettings.fullGreeting(this),
        wakeWord = NovaSettings.wakeWord(this),
        headsetWake = NovaSettings.headsetWake(this),
        keepHeadsetDuringMusic = NovaSettings.keepHeadsetDuringMusic(this),
        sleepWithoutHeadset = NovaSettings.sleepWithoutHeadset(this),
        headsets = connectedHeadsets(),
        voices = previewTts?.takeIf { previewReady }?.let { preview ->
            NovaVoice.choices(preview).map { VoiceChoice(it.name, NovaVoice.label(it), NovaVoice.natural(it)) }
        }.orEmpty(),
        voiceName = NovaSettings.voiceName(this) ?: previewTts?.takeIf { previewReady }?.let { NovaVoice.best(it)?.name },
        voiceStyle = NovaSettings.voiceStyle(this),
        announceMessages = NovaSettings.announceMessages(this),
        announceCalls = NovaSettings.announceCalls(this),
        answerCallsByVoice = NovaSettings.answerCallsByVoice(this),
        canAnswerCalls = checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED,
        rideBriefing = NovaSettings.rideBriefing(this),
        headsUps = NovaSettings.headsUps(this),
        rideRecorder = NovaSettings.rideRecorder(this),
        onScreen = NovaSettings.onScreen(this),
        busyReplyTemplate = NovaSettings.busyReplyTemplate(this) ?: com.supernova.brain.BusyMessage.DEFAULT_TEMPLATE,
        busyReplyPreview = com.supernova.brain.BusyMessage.text(NovaSettings.busyReplyTemplate(this), com.supernova.brain.Facts.name(PhoneMemory(this))),
        liveVoice = NovaSettings.liveVoice(this),
        liveVoiceName = NovaSettings.liveVoiceName(this),
        memoryFacts = PhoneMemory(this).facts(),
        diary = com.supernova.assistant.core.DiaryStore.entries().filter { it.text.isNotBlank() }.sortedByDescending { it.date }
            .map { it.date.format(java.time.format.DateTimeFormatter.ofPattern("EEE d MMM", java.util.Locale.ENGLISH)) + ": " + it.text },
        aiKeys = (NovaSettings.AI_SERVICES + NovaSettings.TRAFFIC_SERVICE).associateWith { NovaSettings.aiKey(this, it) != null },
        overOtherApps = android.provider.Settings.canDrawOverlays(this),
        emergencyContacts = EmergencyContacts.all(this).map { it.name },
    )

    /** The names Android's permission screens use. */
    private fun permissionName(permission: String): String = when (permission) {
        Manifest.permission.RECORD_AUDIO -> "Microphone"
        Manifest.permission.CALL_PHONE, Manifest.permission.READ_PHONE_STATE -> "Phone"
        Manifest.permission.READ_CONTACTS -> "Contacts"
        Manifest.permission.BLUETOOTH_CONNECT -> "Nearby devices"
        Manifest.permission.ACCESS_COARSE_LOCATION -> "Location (for weather and sharing where you are)"
        Manifest.permission.SEND_SMS -> "SMS (for texting by voice)"
        Manifest.permission.READ_CALL_LOG -> "Call log (to say who called)"
        Manifest.permission.ANSWER_PHONE_CALLS -> "Phone (to answer calls when you say yes)"
        Manifest.permission.READ_CALENDAR -> "Calendar (for what's on today)"
        Manifest.permission.POST_NOTIFICATIONS -> "Notifications"
        else -> permission.substringAfterLast('.')
    }

    /** Writes the report (the event log and how Nova is set up) and opens Android's share sheet with it. */
    private fun sendReport() {
        lifecycleScope.launch {
            val file = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { Report.write(this@MainActivity, setupStatus()) }
                    .onFailure { EventLog.add("REPORT", "Couldn't write the report: ${it.message}") }
                    .getOrNull()
            } ?: return@launch
            runCatching { startActivity(Report.shareIntent(this@MainActivity, file)) }
                .onFailure { EventLog.add("REPORT", "Couldn't open the share sheet: ${it.message}") }
        }
    }

    private fun hasMicPermission(): Boolean {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) return true
        EventLog.add("NOVA", "Grant the microphone permission first")
        permissionLauncher.launch(wantedPermissions)
        return false
    }

    private fun startNova() {
        if (hasMicPermission()) NovaService.start(this)
    }

    private fun talkToNova() {
        if (hasMicPermission()) NovaService.talk(this)
    }

    /** Sends one tiny question to an AI service, to check that its key works. */
    private fun testAi(service: String, onResult: (String) -> Unit) {
        if (service == NovaSettings.TRAFFIC_SERVICE) {
            val key = NovaSettings.aiKey(this, service) ?: return onResult("Save a key first")
            onResult("Testing…")
            lifecycleScope.launch {
                val found = runCatching { TrafficClient(key).find("Dhaka", 23.81, 90.41) }
                onResult(
                    found.fold(
                        onSuccess = { if (it != null) "Works ✅" else "The key works, but TomTom didn't answer properly. Try again." },
                        onFailure = { if (it is BadTrafficKey) "Didn't work: TomTom didn't accept the key" else "Didn't work: ${it.message}" },
                    ),
                )
            }
            return
        }
        val providers = NovaSettings.aiProvidersFor(this, service)
        if (providers.isEmpty()) {
            onResult("Save a key first")
            return
        }
        onResult("Testing…")
        lifecycleScope.launch {
            val outcome = runCatching {
                LlmBrain(ProviderPool(providers)).ask(
                    listOf(ChatMessage("user", "Reply with just the word OK.")),
                    "You are checking that an API key works.",
                )
            }
            onResult(
                outcome.fold(
                    onSuccess = { "Works ✅ (model ${it.provider.model})" },
                    onFailure = {
                        EventLog.add("AI", "Test of $service failed: ${it.message}")
                        "Didn't work: ${it.message}"
                    },
                ),
            )
        }
    }

    private fun redialCatcherAllowed(): Boolean =
        getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_CALL_REDIRECTION)

    /** Asks Android to let SuperNova see outgoing calls before they dial (the "call redirection" role). */
    private fun requestRedialCatcher() {
        val roles = getSystemService(RoleManager::class.java)
        when {
            !roles.isRoleAvailable(RoleManager.ROLE_CALL_REDIRECTION) ->
                EventLog.add("ACCESS", "This phone doesn't offer call redirection")
            roles.isRoleHeld(RoleManager.ROLE_CALL_REDIRECTION) -> EventLog.add("ACCESS", "Redial can already wake Nova")
            else -> redialRoleLauncher.launch(roles.createRequestRoleIntent(RoleManager.ROLE_CALL_REDIRECTION))
        }
    }

    private fun openNotificationAccess() {
        val component = ComponentName(this, MediaWatcherService::class.java).flattenToString()
        try {
            startActivity(
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component),
            )
        } catch (e: Exception) {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
    }

    @SuppressLint("BatteryLife") // a personal app that must keep running during rides
    private fun openBatterySettings() {
        try {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        } catch (e: Exception) {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    private fun music(command: String) {
        val controller = MediaWatch.controllers.firstOrNull()
        if (controller == null) {
            EventLog.add(
                "MUSIC",
                if (MediaWatch.hasAccess(this)) "No music app is active. Start some music first."
                else "Turn on Notification access first",
            )
            return
        }
        val controls = controller.transportControls
        when (command) {
            "previous" -> controls.skipToPrevious()
            "next" -> controls.skipToNext()
            else -> if (controller.playbackState?.state == PlaybackState.STATE_PLAYING) controls.pause() else controls.play()
        }
        EventLog.add("MUSIC", "Sent \"$command\" to ${controller.packageName}")
    }
}
