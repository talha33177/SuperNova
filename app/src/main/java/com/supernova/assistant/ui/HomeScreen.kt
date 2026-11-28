package com.supernova.assistant.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.supernova.assistant.R
import com.supernova.assistant.core.ChatLine
import com.supernova.assistant.core.NovaSettings

/**
 * The main screen: whether Nova is on, the one thing to do next (talk to her, or turn her on), anything
 * still to set up, the state of your ride setup, the latest conversation, and things to try saying.
 */
@Composable
fun HomeScreen(
    status: SetupStatus,
    running: Boolean,
    talking: Boolean,
    chat: List<ChatLine>,
    actions: NovaActions,
    onOpenSettings: (SettingsPage?) -> Unit,
    onOpenChat: () -> Unit,
) {
    val state = when {
        talking -> NovaState.LISTENING
        running -> NovaState.ON
        else -> NovaState.OFF
    }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 64.dp).padding(start = 20.dp, end = 8.dp),
            ) {
                NovaMark(state, 22.dp, still = true)
                Spacer(Modifier.width(10.dp))
                Text("SUPERNOVA", style = MaterialTheme.typography.titleSmall.copy(letterSpacing = MaterialTheme.typography.labelMedium.letterSpacing * 1.6f), modifier = Modifier.weight(1f))
                IconButton(onClick = onOpenChat) { NovaIcon(R.drawable.ic_chat_bubble, contentDescription = "Chat") }
                IconButton(onClick = { onOpenSettings(null) }) { NovaIcon(R.drawable.ic_settings, contentDescription = "Settings") }
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 28.dp),
        ) {
            item { Hero(state, status, actions, Modifier.padding(horizontal = 20.dp)) }
            if (!status.essentialsDone) item { FinishSetup(status, actions, Modifier.padding(horizontal = 20.dp)) }
            item { RideSetup(status, onOpenSettings, Modifier.padding(horizontal = 20.dp)) }
            if (chat.isNotEmpty()) item { Recent(chat, onOpenChat, Modifier.padding(horizontal = 20.dp)) }
            item { TrySaying(status) }
        }
    }
}

@Composable
private fun Hero(state: NovaState, status: SetupStatus, actions: NovaActions, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    val label: String
    val headline: String
    val detail: String
    when (state) {
        NovaState.LISTENING -> {
            label = "Listening"
            headline = "Go ahead,\nI'm listening"
            detail = "Talk naturally. Say “bye” when you're done."
        }
        NovaState.ON -> {
            label = "Nova is on"
            headline = if (status.wakeWord) "Say\n“Hey Nova”" else "Ready when\nyou are"
            detail = when {
                status.wakeWord && status.redialCatcher -> "Or press your headset button twice. It works with the phone locked."
                status.wakeWord -> "It works with the phone locked, through your headset or the phone."
                status.redialCatcher -> "Tap Talk to Nova, or press your headset button twice."
                else -> "Tap Talk to Nova to start."
            }
        }
        NovaState.OFF -> {
            label = "Nova is off"
            headline = "Nova is\nresting"
            detail = "Turn her on to talk hands-free, even with the phone locked in your pocket."
        }
    }
    Column(modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // Nova herself: her supernova drifts while she waits and moves with the voice in a conversation.
            // About a third of the width; the headline steps down a little rather than break "Hey Nova" apart
            // (phones with a larger display size or font have less room).
            val mark = (maxWidth * 0.36f).coerceIn(100.dp, 140.dp)
            val display = MaterialTheme.typography.displayMedium
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Dot(if (state == NovaState.OFF) scheme.outline else scheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text(label.uppercase(), style = MaterialTheme.typography.labelMedium, color = if (state == NovaState.OFF) scheme.faint else scheme.primary)
                    }
                    Gap(14.dp)
                    Text(
                        headline,
                        style = display,
                        softWrap = false,
                        autoSize = TextAutoSize.StepBased(minFontSize = 28.sp, maxFontSize = display.fontSize, stepSize = 1.sp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                NovaMark(state, mark)
            }
        }
        Gap(18.dp)
        Text(detail, style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant)
        Gap(26.dp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (state == NovaState.OFF) {
                PrimaryButton("Turn Nova on", actions.startNova, Modifier.weight(1f), icon = R.drawable.ic_power_settings_new)
            } else {
                PrimaryButton(
                    if (state == NovaState.LISTENING) "Listening…" else "Talk to Nova",
                    actions.talk,
                    Modifier.weight(1f),
                    enabled = state != NovaState.LISTENING,
                    icon = R.drawable.ic_mic,
                )
                Spacer(Modifier.width(10.dp))
                RingIconButton(R.drawable.ic_power_settings_new, "Turn Nova off", actions.stopNova)
            }
        }
    }
}

/** What Nova can't work properly without, each with the button that fixes it. */
@Composable
private fun FinishSetup(status: SetupStatus, actions: NovaActions, modifier: Modifier) {
    Column(modifier) {
        SectionLabel("Finish setting up", color = MaterialTheme.colorScheme.error)
        GroupOf(
            buildList<@Composable () -> Unit> {
                if (status.missingPermissions.isNotEmpty()) add {
                    ListRow(
                        "Allow access",
                        icon = R.drawable.ic_verified_user,
                        summary = status.missingPermissions.joinToString(),
                    ) { SecondaryButton("Allow", actions.requestPermissions, compact = true) }
                }
                if (!status.notificationAccess) add {
                    ListRow("Notification access", icon = R.drawable.ic_notifications, summary = "To control music and read messages") {
                        SecondaryButton("Open", actions.openNotificationAccess, compact = true)
                    }
                }
                if (!status.batteryUnrestricted) add {
                    ListRow("Unrestricted battery", icon = R.drawable.ic_battery_full, summary = "So Android never stops Nova") {
                        SecondaryButton("Open", actions.openBatterySettings, compact = true)
                    }
                }
            },
        )
    }
}

/** The headset, "Hey Nova", the AI and the emergency contacts at a glance; each opens its settings. */
@Composable
private fun RideSetup(status: SetupStatus, onOpenSettings: (SettingsPage?) -> Unit, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    val headset = status.headsets.firstOrNull()
    val ai = NovaSettings.AI_SERVICES.filter { status.aiKeys[it] == true }
    Column(modifier) {
        SectionLabel("Ride setup")
        GroupOf(
            listOf<@Composable () -> Unit>(
                {
                    ListRow(
                        "Headset",
                        icon = R.drawable.ic_sports_motorsports,
                        summary = headset?.let { "$it connected" } ?: "Not connected",
                        summaryColor = if (headset != null) scheme.good else scheme.onSurfaceVariant,
                        onClick = { onOpenSettings(SettingsPage.LISTENING) },
                    ) { Chevron() }
                },
                {
                    ListRow(
                        "“Hey Nova”",
                        icon = R.drawable.ic_mic,
                        summary = when {
                            !status.wakeWord -> "Off"
                            status.headsetWake -> "On · headset mic when connected"
                            else -> "On · through the phone's mic"
                        },
                        onClick = { onOpenSettings(SettingsPage.LISTENING) },
                    ) { Chevron() }
                },
                {
                    ListRow(
                        "AI answers",
                        icon = R.drawable.ic_bolt,
                        summary = when {
                            ai.isEmpty() -> "No key yet · add a free one"
                            status.liveVoice && "Gemini" in ai -> "Live voice · " + ai.joinToString()
                            else -> ai.joinToString()
                        },
                        summaryColor = if (ai.isEmpty()) scheme.error else scheme.onSurfaceVariant,
                        onClick = { onOpenSettings(SettingsPage.AI) },
                    ) { Chevron() }
                },
                {
                    ListRow(
                        "Emergency contacts",
                        icon = R.drawable.ic_sos,
                        summary = status.emergencyContacts.joinToString().ifEmpty { "None yet" },
                        summaryColor = if (status.emergencyContacts.isEmpty()) scheme.error else scheme.onSurfaceVariant,
                        onClick = { onOpenSettings(SettingsPage.EMERGENCY) },
                    ) { Chevron() }
                },
            ),
        )
    }
}

/** The last few lines of the conversation, spoken or typed. */
@Composable
private fun Recent(chat: List<ChatLine>, onOpenChat: () -> Unit, modifier: Modifier) {
    Column(modifier) {
        SectionLabel("Recent") {
            TextButton(onClick = onOpenChat) { Text("Open chat", style = MaterialTheme.typography.titleSmall) }
        }
        Group(Modifier.clickable(onClick = onOpenChat)) {
            chat.takeLast(RECENT_LINES).forEachIndexed { i, line ->
                if (i > 0) GroupDivider(inset = 16.dp)
                TranscriptRow(line)
            }
        }
    }
}

/** One line of a conversation as a transcript: who, what, when. */
@Composable
internal fun TranscriptRow(line: ChatLine) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 13.dp)) {
        Text(
            when {
                line.note -> "NOTE"
                line.fromNova -> "NOVA"
                else -> "YOU"
            },
            style = MaterialTheme.typography.labelMedium,
            color = if (line.fromNova && !line.note) scheme.primary else scheme.faint,
            modifier = Modifier.width(54.dp).padding(top = 3.dp),
        )
        Text(line.shownText, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(10.dp))
        Text(line.time, style = MaterialTheme.typography.labelSmall, color = scheme.faint, modifier = Modifier.padding(top = 3.dp))
    }
}

/** Things to say, so it's easy to find out what Nova can do. */
@Composable
private fun TrySaying(status: SetupStatus) {
    val ideas = listOf(
        "Call Ammu",
        "What's on today?",
        "Read my messages",
        "Take me home",
        "Play some music",
        "Remind me at 6 to buy fuel",
        "How's the traffic to the office?",
        if (status.memoryFacts.isEmpty()) "My name is …" else "What do you know about me?",
    )
    Column {
        SectionLabel("Try saying", Modifier.padding(horizontal = 20.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        ) {
            ideas.forEach { QuotePill(it) }
        }
    }
}

/** Rows on one panel with hairlines between them. */
@Composable
fun GroupOf(rows: List<@Composable () -> Unit>, inset: androidx.compose.ui.unit.Dp = ICON_INSET) {
    Group {
        rows.forEachIndexed { i, row ->
            if (i > 0) GroupDivider(inset)
            row()
        }
    }
}

/** What a chat line says, without the emoji older versions put in front of notes. */
internal val ChatLine.shownText: String
    get() = text.removePrefix("💜 ").removePrefix("🗑 ")

/** How many of the latest conversation lines the home screen shows. */
private const val RECENT_LINES = 3
