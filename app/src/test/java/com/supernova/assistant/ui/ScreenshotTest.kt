package com.supernova.assistant.ui

import android.app.Application
import android.content.pm.ActivityInfo
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.supernova.assistant.R
import com.supernova.assistant.core.ChatLine
import com.supernova.assistant.core.LogEntry
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.supernova.brain.BusyMessage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Draws each screen to a PNG on the PC, in dark and light, so the look can be checked without a phone:
 * `./gradlew :app:testDebugUnitTest --tests "*ScreenshotTest*"` writes them to app/build/screenshots/.
 * The size is a Galaxy M62's screen (411 × 914 dp), drawn at 2x.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h914dp-xhdpi")
class ScreenshotTest {

    private fun shoot(file: String, tall: Boolean = false, width: Int = 411, content: @Composable () -> Unit) {
        for (dark in listOf(true, false)) {
            RuntimeEnvironment.setQualifiers("w${width}dp-${if (tall) "h1900dp" else "h914dp"}-${if (dark) "night" else "notnight"}-xhdpi")
            val app = ApplicationProvider.getApplicationContext<Application>()
            shadowOf(app.packageManager).addOrUpdateActivity(
                ActivityInfo().apply {
                    name = ComponentActivity::class.java.name
                    packageName = app.packageName
                },
            )
            val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
            // Inspection mode: endless animations hold still, so the screen can settle and be drawn.
            activity.setContent { CompositionLocalProvider(LocalInspectionMode provides true) { NovaTheme(content) } }
            shadowOf(Looper.getMainLooper()).idle()
            activity.findViewById<View>(android.R.id.content)
                .captureRoboImage("build/screenshots/$file-${if (dark) "dark" else "light"}.png")
        }
    }

    @Test
    fun home() = shoot("home", tall = true) {
        HomeScreen(status, running = true, talking = false, chat = chat, actions = actions, onOpenSettings = {}, onOpenChat = {})
    }

    @Test
    fun homeOffFirstRun() = shoot("home-setup", tall = true) {
        HomeScreen(
            status.copy(
                missingPermissions = listOf("Microphone", "Calendar"),
                batteryUnrestricted = false,
                aiKeys = emptyMap(),
                headsets = emptyList(),
                emergencyContacts = emptyList(),
            ),
            running = false,
            talking = false,
            chat = emptyList(),
            actions = actions,
            onOpenSettings = {},
            onOpenChat = {},
        )
    }

    @Test
    fun homeListening() = shoot("home-listening") {
        HomeScreen(status, running = true, talking = true, chat = chat, actions = actions, onOpenSettings = {}, onOpenChat = {})
    }

    /** The user's own phone: its display size is set larger, so it's 384 dp wide. The headline must still fit. */
    @Test
    fun homeOnTheUsersPhone() {
        shoot("home-384dp", width = 384) {
            HomeScreen(status, running = true, talking = false, chat = chat, actions = actions, onOpenSettings = {}, onOpenChat = {})
        }
        shoot("home-listening-384dp", width = 384) {
            HomeScreen(status, running = true, talking = true, chat = chat, actions = actions, onOpenSettings = {}, onOpenChat = {})
        }
    }

    @Test
    fun settings() = shoot("settings", tall = true) { settingsPage(null) }

    @Test
    fun settingsPages() {
        for (page in listOf(SettingsPage.LISTENING, SettingsPage.VOICE, SettingsPage.RIDING, SettingsPage.CALLS, SettingsPage.MEMORY, SettingsPage.AI, SettingsPage.EMERGENCY)) {
            shoot("settings-${page.name.lowercase()}", tall = true) { settingsPage(page) }
        }
    }

    @Composable
    private fun settingsPage(page: SettingsPage?) =
        SettingsScreen(status, chatLines = 214, actions = actions, page = page, onPage = {}, onBack = {}, onOpenDiagnostics = {})

    @Test
    fun chat() = shoot("chat") { ChatScreen(chat, thinking = true, actions = actions, onBack = {}) }

    @Test
    fun chatEmpty() = shoot("chat-empty") { ChatScreen(emptyList(), thinking = false, actions = actions, onBack = {}) }

    @Test
    fun diagnostics() = shoot("diagnostics", tall = true) {
        DiagnosticsScreen(
            running = true,
            log = listOf(
                LogEntry(3, "18:21:04.112", "LIVE", "Instant start: Gemini ready 1180 ms after the button"),
                LogEntry(2, "18:20:58.904", "WAKE", "Hey Nova heard through R-01 (score 2.1)"),
                LogEntry(1, "18:20:12.310", "BRIEF", "Ride briefing: Good evening, Talha. It's 27 degrees, clear skies."),
            ),
            actions = actions,
            onBack = {},
        )
    }

    /**
     * Nova's mark: resting, on, and in a conversation with a loud voice; then the sizes the app uses.
     * Screenshots here are drawn in software, so they show the still picture (the launcher icon's); the
     * live GPU shader can only be seen on the phone. Its picture is tools/logo/SupernovaArt.java's.
     */
    @Test
    fun mark() = shoot("mark") {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                NovaMark(NovaState.OFF, 118.dp)
                NovaMark(NovaState.ON, 118.dp)
                NovaMark(NovaState.LISTENING, 118.dp, voice = 0.8f)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                NovaMark(NovaState.LISTENING, 20.dp)
                NovaMark(NovaState.ON, 22.dp)
                NovaMark(NovaState.ON, 76.dp)
                NovaMark(NovaState.ON, 136.dp)
            }
            NovaMark(NovaState.ON, 340.dp)
        }
    }

    /** The launcher icon, as Android shows it in a circle. */
    @Test
    fun appIcon() = shoot("app-icon") {
        Box(Modifier.size(220.dp).clip(CircleShape)) {
            Image(painterResource(R.drawable.ic_launcher_background), null, Modifier.size(220.dp))
            Image(painterResource(R.mipmap.ic_launcher_foreground), null, Modifier.size(220.dp))
        }
    }

    companion object {
        private val now = System.currentTimeMillis()
        val chat = listOf(
            ChatLine(fromNova = false, text = "Hey Nova, call Ammu", at = now - 600_000),
            ChatLine(fromNova = true, text = "Calling Ammu on Robi.", at = now - 598_000, via = "Gemini Live"),
            ChatLine(fromNova = false, text = "What's on today?", at = now - 120_000),
            ChatLine(fromNova = true, text = "Two more things today: Dentist at 4 PM, and Gym at 6 PM.", at = now - 118_000, via = "Gemini Live"),
            ChatLine(fromNova = true, text = "Remembered: I ride a Yamaha R15", at = now - 60_000, note = true),
            ChatLine(fromNova = false, text = "Remember my office ends at 6:30 now", at = now - 30_000, typed = true),
            ChatLine(fromNova = true, text = "Got it, 6:30 it is. I'll keep that in mind for your evening rides!", at = now - 28_000, typed = true),
        )

        val status = SetupStatus(
            missingPermissions = emptyList(),
            notificationAccess = true,
            batteryUnrestricted = true,
            redialCatcher = true,
            fullGreeting = false,
            wakeWord = true,
            headsetWake = true,
            keepHeadsetDuringMusic = false,
            sleepWithoutHeadset = false,
            headsets = listOf("R-01"),
            voices = listOf(
                VoiceChoice("en-gb-x-gba-local", "British English, voice GBA", natural = true),
                VoiceChoice("en-in-x-ena-local", "Indian English, voice ENA"),
                VoiceChoice("en-us-x-tpc-local", "US English, voice TPC", natural = true),
            ),
            voiceName = "en-gb-x-gba-local",
            announceMessages = true,
            announceCalls = true,
            rideBriefing = true,
            headsUps = true,
            rideRecorder = true,
            onScreen = true,
            busyReplyTemplate = BusyMessage.DEFAULT_TEMPLATE,
            busyReplyPreview = BusyMessage.text(null, "Talha"),
            liveVoice = true,
            liveVoiceName = "Leda",
            memoryFacts = listOf("My name is Talha", "My office is in Gulshan", "I ride a Yamaha R15"),
            diary = listOf("Fri 27 Nov: Rode to Gulshan in the rain; called Ammu on the way back."),
            overOtherApps = true,
            emergencyContacts = listOf("Ammu", "Faisal"),
            voiceStyle = "Bright",
            aiKeys = mapOf("Groq" to true, "Gemini" to true, "OpenRouter" to false, "TomTom" to false),
        )

        val actions = NovaActions(
            requestPermissions = {}, openNotificationAccess = {}, openBatterySettings = {}, startNova = {}, stopNova = {},
            talk = {}, allowRedialCatcher = {}, setWakeWord = {}, setHeadsetWake = {}, setKeepHeadsetDuringMusic = {},
            setSleepWithoutHeadset = {}, chooseVoice = {}, chooseVoiceStyle = {}, setAnnounceMessages = {},
            setAnnounceCalls = {}, setRideBriefing = {}, setHeadsUps = {}, setRideRecorder = {}, setOnScreen = {}, saveBusyReply = {},
            setLiveVoice = {}, chooseLiveVoice = {}, forgetFact = {}, forgetAllFacts = {}, clearDiary = {},
            sendChat = {}, clearChat = {}, allowOverOtherApps = {}, removeEmergencyContact = {}, getMoreVoices = {},
            setFullGreeting = {}, forgetSims = {}, saveAiKey = { _, _ -> }, testAi = { _, _ -> },
            runTest = { _, _ -> }, musicPrevious = {}, musicPlayPause = {}, musicNext = {},
        )
    }
}
