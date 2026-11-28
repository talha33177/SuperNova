package com.supernova.assistant.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.supernova.assistant.R
import com.supernova.assistant.core.LiveSession
import com.supernova.assistant.core.NovaSettings
import com.supernova.assistant.core.NovaVoice

/** The pages of Settings, each opened from the list on the first page. */
enum class SettingsPage(val title: String) {
    LISTENING("“Hey Nova” and listening"),
    VOICE("Voice"),
    BUTTON("Headset button"),
    AI("AI services"),
    RIDING("Briefing and alerts"),
    CALLS("Calls"),
    MESSAGES("Messages"),
    MAPS("Maps and traffic"),
    EMERGENCY("Emergency"),
    MEMORY("Memory"),
    SETUP("Permissions"),
}

/**
 * Settings: a list of topics, each opening a short page ([page]; null is the list). Every option says in
 * a line what it does; the longer story is in a footnote at most.
 */
@Composable
fun SettingsScreen(
    status: SetupStatus,
    chatLines: Int,
    actions: NovaActions,
    page: SettingsPage?,
    onPage: (SettingsPage?) -> Unit,
    onBack: () -> Unit,
    onOpenDiagnostics: () -> Unit,
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { TopBar(page?.title ?: "Settings", onBack = { if (page != null) onPage(null) else onBack() }) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding() + 36.dp,
            ),
        ) {
            item {
                when (page) {
                    null -> Topics(status, onPage, onOpenDiagnostics, actions.sendReport)
                    SettingsPage.LISTENING -> ListeningPage(status, actions)
                    SettingsPage.VOICE -> VoicePage(status, actions)
                    SettingsPage.BUTTON -> ButtonPage(status, actions)
                    SettingsPage.AI -> AiPage(status, actions)
                    SettingsPage.RIDING -> RidingPage(status, actions)
                    SettingsPage.CALLS -> CallsPage(status, actions)
                    SettingsPage.MESSAGES -> MessagesPage(status, actions)
                    SettingsPage.MAPS -> MapsPage(status, actions)
                    SettingsPage.EMERGENCY -> EmergencyPage(status, actions)
                    SettingsPage.MEMORY -> MemoryPage(status, chatLines, actions)
                    SettingsPage.SETUP -> SetupPage(status, actions)
                }
            }
        }
    }
}

@Composable
private fun Topics(status: SetupStatus, onPage: (SettingsPage?) -> Unit, onOpenDiagnostics: () -> Unit, onSendReport: () -> Unit) {
    val ai = NovaSettings.AI_SERVICES.filter { status.aiKeys[it] == true }
    val riding = listOfNotNull(
        "briefing".takeIf { status.rideBriefing },
        "heads-ups".takeIf { status.headsUps },
        "ride log".takeIf { status.rideRecorder },
    )
    Column {
        SectionLabel("Talking to Nova")
        GroupOf(
            listOf<@Composable () -> Unit>(
                {
                    Topic(
                        SettingsPage.LISTENING, R.drawable.ic_mic, onPage,
                        when {
                            !status.wakeWord -> "Off"
                            status.headsetWake -> "On · headset mic when connected"
                            else -> "On · phone mic"
                        },
                    )
                },
                {
                    Topic(
                        SettingsPage.VOICE, R.drawable.ic_record_voice_over, onPage,
                        if (status.liveVoice) "Gemini voice: ${status.liveVoiceName}" else "Phone voice · ${status.voiceStyle}",
                    )
                },
                {
                    Topic(
                        SettingsPage.BUTTON, R.drawable.ic_headphones, onPage,
                        if (status.redialCatcher) "Press twice to talk" else "Not set up",
                        attention = !status.redialCatcher,
                    )
                },
                { Topic(SettingsPage.AI, R.drawable.ic_bolt, onPage, ai.joinToString().ifEmpty { "No key yet" }, attention = ai.isEmpty()) },
            ),
        )
        SectionLabel("While riding")
        GroupOf(
            listOf<@Composable () -> Unit>(
                {
                    Topic(
                        SettingsPage.RIDING, R.drawable.ic_sports_motorsports, onPage,
                        riding.joinToString().replaceFirstChar(Char::uppercaseChar).ifEmpty { "All off" },
                    )
                },
                { Topic(SettingsPage.CALLS, R.drawable.ic_call, onPage, if (status.announceCalls) "Says who's calling" else "Quiet") },
                { Topic(SettingsPage.MESSAGES, R.drawable.ic_sms, onPage, if (status.announceMessages) "Announces new messages" else "Quiet") },
                {
                    Topic(
                        SettingsPage.MAPS, R.drawable.ic_near_me, onPage,
                        if (status.aiKeys[NovaSettings.TRAFFIC_SERVICE] == true) "Google Maps · live traffic" else "Google Maps",
                    )
                },
            ),
        )
        SectionLabel("Safety and memory")
        GroupOf(
            listOf<@Composable () -> Unit>(
                {
                    Topic(
                        SettingsPage.EMERGENCY, R.drawable.ic_sos, onPage,
                        status.emergencyContacts.joinToString().ifEmpty { "No contacts yet" },
                        attention = status.emergencyContacts.isEmpty(),
                    )
                },
                {
                    val facts = status.memoryFacts.size
                    val days = status.diary.size
                    Topic(
                        SettingsPage.MEMORY, R.drawable.ic_psychology, onPage,
                        listOfNotNull(
                            if (facts == 1) "1 thing about you" else "$facts things about you",
                            (if (days == 1) "1 diary day" else "$days diary days").takeIf { days > 0 },
                        ).joinToString(" · "),
                    )
                },
            ),
        )
        SectionLabel("System")
        GroupOf(
            listOf<@Composable () -> Unit>(
                {
                    Topic(
                        SettingsPage.SETUP, R.drawable.ic_verified_user, onPage,
                        if (status.essentialsDone) "All set" else "Needs attention",
                        attention = !status.essentialsDone,
                    )
                },
                { ListRow("Diagnostics", icon = R.drawable.ic_monitoring, summary = "Tests and the event log", onClick = onOpenDiagnostics) { Chevron() } },
                { ListRow("Send a report", icon = R.drawable.ic_share, summary = "Something wrong? Send the event log", onClick = onSendReport) },
            ),
        )
    }
}

@Composable
private fun Topic(page: SettingsPage, @DrawableRes icon: Int, onPage: (SettingsPage?) -> Unit, summary: String, attention: Boolean = false) {
    ListRow(
        page.title,
        icon = icon,
        summary = summary,
        summaryColor = if (attention) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        onClick = { onPage(page) },
    ) { Chevron() }
}

/** The first group on a page sits a little below the title. */
@Composable
private fun PageStart() = Gap(8.dp)

private val NO_ICONS = 16.dp

@Composable
private fun ListeningPage(status: SetupStatus, actions: NovaActions) {
    Column {
        PageStart()
        GroupOf(
            buildList<@Composable () -> Unit> {
                add {
                    SwitchRow(
                        "Listen for “Hey Nova”", status.wakeWord, actions.setWakeWord,
                        summary = "Heard on the phone, offline. Nothing is sent anywhere until you call her.",
                    )
                }
                if (status.wakeWord) {
                    add {
                        SwitchRow(
                            "Use the headset's mic", status.headsetWake, actions.setHeadsetWake,
                            summary = "With a helmet or earbuds connected and no music playing, Nova listens through their mic.",
                        )
                    }
                    if (status.headsetWake) add {
                        SwitchRow(
                            "Keep it during music", status.keepHeadsetDuringMusic, actions.setKeepHeadsetDuringMusic,
                            summary = "“Hey Nova” works over music too, but the music then sounds like a phone call.",
                        )
                    }
                    add {
                        SwitchRow(
                            "Sleep without a headset", status.sleepWithoutHeadset, actions.setSleepWithoutHeadset,
                            summary = "Saves battery: Nova only listens while a headset is connected.",
                        )
                    }
                }
            },
            inset = NO_ICONS,
        )
        Footnote("While music plays, the phone's mic can't hear you in a helmet: press your headset button twice to call Nova.")
        SectionLabel("When she answers")
        GroupOf(
            listOf<@Composable () -> Unit>(
                {
                    if (status.overOtherApps) {
                        SwitchRow(
                            "Show Nova on screen", status.onScreen, actions.setOnScreen,
                            summary = "With the phone unlocked, her supernova appears at the bottom while you talk, like Siri. Tap it to stop her.",
                        )
                    } else {
                        ListRow(
                            "Show Nova on screen",
                            summary = "Needs “Display over other apps”",
                            summaryColor = MaterialTheme.colorScheme.error,
                        ) { SecondaryButton("Allow", actions.allowOverOtherApps, compact = true) }
                    }
                },
                {
                    SwitchRow(
                        "Full greeting every time", status.fullGreeting, actions.setFullGreeting,
                        summary = "Off: a full hello once a day, then she just listens.",
                    )
                },
            ),
            inset = NO_ICONS,
        )
    }
}

/** Google's own words for each Gemini voice. */
private val LIVE_VOICE_NOTES = mapOf("Leda" to "Youthful", "Aoede" to "Breezy", "Kore" to "Firm", "Zephyr" to "Bright")

@Composable
private fun VoicePage(status: SetupStatus, actions: NovaActions) {
    Column {
        PageStart()
        GroupOf(
            listOf<@Composable () -> Unit>(
                {
                    SwitchRow(
                        "Gemini Live voice", status.liveVoice, actions.setLiveVoice,
                        summary = "A natural voice, quicker answers, and you can interrupt her. Uses your Gemini key.",
                    )
                },
            ),
            inset = NO_ICONS,
        )
        if (status.liveVoice && status.aiKeys["Gemini"] != true) {
            Footnote("Add a Gemini key under AI services first: until then Nova uses the phone voice.")
        }
        if (status.liveVoice) {
            SectionLabel("Gemini voice")
            GroupOf(
                LiveSession.VOICES.map { name ->
                    @Composable { ChoiceRow(name, name == status.liveVoiceName, { actions.chooseLiveVoice(name) }, summary = LIVE_VOICE_NOTES[name]) }
                },
                inset = NO_ICONS,
            )
        }
        SectionLabel("Phone voice style")
        GroupOf(
            NovaVoice.styles.map { (style, _) ->
                @Composable { ChoiceRow(style, style == status.voiceStyle, { actions.chooseVoiceStyle(style) }) }
            },
            inset = NO_ICONS,
        )
        SectionLabel("Phone voice")
        if (status.voices.isEmpty()) {
            Footnote("Loading voices… If none appear, install Speech Services by Google from the Play Store.")
        } else {
            GroupOf(
                status.voices.map { choice ->
                    @Composable {
                        ChoiceRow(
                            choice.label,
                            choice.name == status.voiceName,
                            { actions.chooseVoice(choice.name) },
                            summary = if (choice.natural) "One of the most natural" else null,
                        )
                    }
                } + listOf<@Composable () -> Unit>({ ActionRow("Get more voices", actions.getMoreVoices, icon = R.drawable.ic_open_in_new) }),
                inset = NO_ICONS,
            )
        }
        Footnote("The phone voice speaks when Live voice is off or can't connect. Tap a voice or style to hear it.")
    }
}

@Composable
private fun ButtonPage(status: SetupStatus, actions: NovaActions) {
    Column {
        PageStart()
        GroupOf(
            listOf<@Composable () -> Unit>(
                {
                    ListRow(
                        "Press twice to talk",
                        summary = if (status.redialCatcher) "On" else "Not allowed yet",
                        summaryColor = if (status.redialCatcher) MaterialTheme.colorScheme.good else MaterialTheme.colorScheme.error,
                    ) {
                        if (status.redialCatcher) {
                            NovaIcon(R.drawable.ic_check, tint = MaterialTheme.colorScheme.good)
                        } else {
                            SecondaryButton("Allow", actions.allowRedialCatcher, compact = true)
                        }
                    }
                },
            ),
            inset = NO_ICONS,
        )
        Footnote(
            "Many headsets, like your helmet, redial your last call when you press the main button twice. With this " +
                "allowed, Nova catches that redial before it dials and answers you instead. Only while Nova is on and the " +
                "phone is locked.",
        )
    }
}

@Composable
private fun AiPage(status: SetupStatus, actions: NovaActions) {
    Column {
        Footnote(
            "Nova handles calls, music and the time by herself. For anything else she asks a free AI service: these, in " +
                "this order, switching when one reaches its free limit. Keys are stored encrypted on this phone.",
        )
        for (service in NovaSettings.AI_SERVICES) {
            KeyEditor(service, saved = status.aiKeys[service] == true, actions)
        }
    }
}

@Composable
private fun RidingPage(status: SetupStatus, actions: NovaActions) {
    Column {
        PageStart()
        GroupOf(
            listOf<@Composable () -> Unit>(
                {
                    SwitchRow(
                        "Ride briefing", status.rideBriefing, actions.setRideBriefing,
                        summary = "When your headset connects: the weather, missed calls, messages and your next event. At most every 2 hours.",
                    )
                },
                {
                    SwitchRow(
                        "Heads-ups", status.headsUps, actions.setHeadsUps,
                        summary = "Rain within the hour, an event in 15 minutes, battery at 15 %. Once each, never mid-conversation.",
                    )
                },
                {
                    SwitchRow(
                        "Record ride motion", status.rideRecorder, actions.setRideRecorder,
                        summary = "Bumps and braking, once a second, never where you are. Kept a week, to build crash detection later.",
                    )
                },
            ),
            inset = NO_ICONS,
        )
    }
}

@Composable
private fun CallsPage(status: SetupStatus, actions: NovaActions) {
    Column {
        PageStart()
        GroupOf(
            buildList<@Composable () -> Unit> {
                add {
                    SwitchRow(
                        "Say who's calling", status.announceCalls, actions.setAnnounceCalls,
                        summary = "Over the ring, only in your headset. After a missed call she offers to call back.",
                    )
                }
                // Answering needs her to say who's calling first.
                if (status.announceCalls) {
                    add {
                        SwitchRow(
                            "Answer by voice", status.answerCallsByVoice, actions.setAnswerCallsByVoice,
                            summary = "She asks \"Should I answer?\": say yes, or no. \"No, I'm riding\" also sends your busy message.",
                        )
                    }
                }
            },
            inset = NO_ICONS,
        )
        if (status.answerCallsByVoice && status.announceCalls && !status.canAnswerCalls) {
            GroupOf(listOf<@Composable () -> Unit>({ ActionRow("Allow Nova to answer phone calls", actions.requestPermissions) }), inset = NO_ICONS)
        }
        SectionLabel("SIM cards")
        GroupOf(listOf<@Composable () -> Unit>({ ActionRow("Forget the SIM chosen for each contact", actions.forgetSims) }), inset = NO_ICONS)
        Footnote("For someone you've called before, Nova uses the SIM from your call history and says which. Otherwise she asks once.")
    }
}

@Composable
private fun MessagesPage(status: SetupStatus, actions: NovaActions) {
    Column {
        PageStart()
        GroupOf(
            listOf<@Composable () -> Unit>(
                {
                    SwitchRow(
                        "Announce new messages", status.announceMessages, actions.setAnnounceMessages,
                        summary = "WhatsApp, SMS, Messenger, Telegram, imo, Viber and Signal, while a headset is connected. Group chats stay quiet.",
                    )
                },
            ),
            inset = NO_ICONS,
        )
        SectionLabel("Your busy message")
        BusyReplyEditor(status, actions)
        Footnote("After Nova reads you a message, say “send the busy message” or “tell them I'm riding”. Write {name} where your name goes.")
    }
}

@Composable
private fun MapsPage(status: SetupStatus, actions: NovaActions) {
    Column {
        PageStart()
        GroupOf(
            listOf<@Composable () -> Unit>(
                {
                    ListRow(
                        "Open Maps while locked",
                        summary = if (status.overOtherApps) "Allowed" else "Needs “Display over other apps”",
                        summaryColor = if (status.overOtherApps) MaterialTheme.colorScheme.good else MaterialTheme.colorScheme.error,
                    ) {
                        if (status.overOtherApps) {
                            NovaIcon(R.drawable.ic_check, tint = MaterialTheme.colorScheme.good)
                        } else {
                            SecondaryButton("Allow", actions.allowOverOtherApps, compact = true)
                        }
                    }
                },
            ),
            inset = NO_ICONS,
        )
        Footnote("“Take me to Gulshan” or “take me home” starts Google Maps directions, spoken in your headset.")
        KeyEditor(NovaSettings.TRAFFIC_SERVICE, saved = status.aiKeys[NovaSettings.TRAFFIC_SERVICE] == true, actions)
        Footnote("“How's the traffic to Uttara?” compares routes with live traffic and tells you the faster one.")
    }
}

@Composable
private fun EmergencyPage(status: SetupStatus, actions: NovaActions) {
    Column {
        PageStart()
        if (status.emergencyContacts.isEmpty()) {
            GroupOf(
                listOf<@Composable () -> Unit>(
                    {
                        ListRow(
                            "No contacts yet",
                            titleColor = MaterialTheme.colorScheme.error,
                            summary = "Say “Hey Nova, add Ammu as my emergency contact”. Up to 5.",
                        )
                    },
                ),
                inset = NO_ICONS,
            )
        } else {
            GroupOf(
                status.emergencyContacts.mapIndexed { i, name ->
                    @Composable {
                        ListRow(name, summary = if (i == 0) "Texted and called" else "Texted") {
                            RemoveButton("Remove $name") { actions.removeEmergencyContact(name) }
                        }
                    }
                },
                inset = NO_ICONS,
            )
        }
        Footnote(
            "Say “emergency”, “help me” or “I've had an accident”. Nova asks once; if you say yes or can't answer, she " +
                "texts your location to these people and calls the first. Add more by voice.",
        )
    }
}

@Composable
private fun MemoryPage(status: SetupStatus, chatLines: Int, actions: NovaActions) {
    Column {
        SectionLabel("What she knows about you")
        if (status.memoryFacts.isEmpty()) {
            Footnote("Nothing yet. Tell her “my name is …” or “remember that my office is in Gulshan”.")
        } else {
            GroupOf(
                status.memoryFacts.asReversed().map { fact ->
                    @Composable {
                        ListRow(fact) {
                            RemoveButton("Forget this") { actions.forgetFact(fact) }
                        }
                    }
                } + listOf<@Composable () -> Unit>({ ActionRow("Forget everything", actions.forgetAllFacts, danger = true) }),
                inset = NO_ICONS,
            )
        }
        SectionLabel("Diary")
        if (status.diary.isEmpty()) {
            Footnote("After each day with conversations, Nova writes a few lines about what mattered, so she remembers earlier days.")
        } else {
            GroupOf(
                status.diary.take(7).map { line ->
                    @Composable { DiaryRow(line) }
                } + listOf<@Composable () -> Unit>({ ActionRow("Forget the diary", actions.clearDiary, danger = true) }),
                inset = NO_ICONS,
            )
        }
        SectionLabel("Conversations")
        GroupOf(
            buildList<@Composable () -> Unit> {
                add {
                    ListRow(
                        if (chatLines == 1) "1 line kept" else "$chatLines lines kept",
                        summary = "Spoken and typed. Your AI service sees the latest part when she answers.",
                    )
                }
                if (chatLines > 0) add { ActionRow("Clear the conversation history", actions.clearChat, danger = true) }
            },
            inset = NO_ICONS,
        )
        Footnote("All of this stays on this phone. Messages she reads out to you aren't kept.")
    }
}

/** "Fri 27 Nov: Rode to Gulshan…" as a date over the text. */
@Composable
private fun DiaryRow(line: String) {
    val date = line.substringBefore(": ", "")
    val text = line.substringAfter(": ")
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        if (date.isNotEmpty()) Text(date.uppercase(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.faint)
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 3.dp))
    }
}

@Composable
private fun SetupPage(status: SetupStatus, actions: NovaActions) {
    val scheme = MaterialTheme.colorScheme
    Column {
        PageStart()
        GroupOf(
            listOf<@Composable () -> Unit>(
                {
                    val ok = status.missingPermissions.isEmpty()
                    ListRow(
                        "Permissions",
                        summary = if (ok) "All allowed" else "Missing: ${status.missingPermissions.joinToString()}",
                        summaryColor = if (ok) scheme.good else scheme.error,
                    ) { if (ok) NovaIcon(R.drawable.ic_check, tint = scheme.good) else SecondaryButton("Allow", actions.requestPermissions, compact = true) }
                },
                {
                    val ok = status.notificationAccess
                    ListRow(
                        "Notification access",
                        summary = if (ok) "On · for your music app and messages" else "Off · Nova can't control music or read messages",
                        summaryColor = if (ok) scheme.good else scheme.error,
                    ) { if (ok) NovaIcon(R.drawable.ic_check, tint = scheme.good) else SecondaryButton("Open", actions.openNotificationAccess, compact = true) }
                },
                {
                    val ok = status.batteryUnrestricted
                    ListRow(
                        "Battery",
                        summary = if (ok) "Unrestricted" else "Restricted · Android may stop Nova",
                        summaryColor = if (ok) scheme.good else scheme.error,
                    ) { if (ok) NovaIcon(R.drawable.ic_check, tint = scheme.good) else SecondaryButton("Open", actions.openBatterySettings, compact = true) }
                },
            ),
            inset = NO_ICONS,
        )
    }
}

private val KEY_HELP = mapOf(
    "Groq" to "Fast. Free key, no card: console.groq.com/keys",
    "Gemini" to "Google's AI, and the Live voice. Free key: aistudio.google.com/apikey",
    "OpenRouter" to "Many free models: openrouter.ai/keys",
    "TomTom" to "Live traffic. Free daily allowance, no card: developer.tomtom.com",
)

/** A key for one service: where to get it, a box to paste it, and Save, Test and Remove. */
@Composable
private fun KeyEditor(service: String, saved: Boolean, actions: NovaActions) {
    // Plain remember (not saved with the screen's state), so a typed key isn't kept anywhere else.
    var key by remember(service) { mutableStateOf("") }
    var result by remember(service) { mutableStateOf<String?>(null) }
    val scheme = MaterialTheme.colorScheme
    Column {
        SectionLabel(if (service == NovaSettings.TRAFFIC_SERVICE) "TomTom traffic key" else service) {
            Text(
                if (saved) "Key saved" else "No key",
                style = MaterialTheme.typography.labelSmall,
                color = if (saved) scheme.good else scheme.faint,
            )
        }
        Group {
            Column(Modifier.padding(16.dp)) {
                Text(KEY_HELP[service].orEmpty(), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                Gap(12.dp)
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it },
                    placeholder = { Text(if (saved) "Paste a new key to replace it" else "Paste your key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    shape = MaterialTheme.shapes.medium,
                    colors = novaTextFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Gap(12.dp)
                Row {
                    PrimaryButton(
                        "Save",
                        onClick = {
                            actions.saveAiKey(service, key)
                            key = ""
                            result = "Saved. Tap Test to check it."
                        },
                        enabled = key.isNotBlank(),
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(10.dp))
                    SecondaryButton("Test", { actions.testAi(service) { result = it } }, Modifier.weight(1f), enabled = saved)
                    if (saved) {
                        Spacer(Modifier.width(10.dp))
                        SecondaryButton(
                            "Remove",
                            {
                                actions.saveAiKey(service, null)
                                result = "Removed"
                            },
                            Modifier.weight(1f),
                            danger = true,
                        )
                    }
                }
                result?.let {
                    Gap(10.dp)
                    Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
            }
        }
    }
}

/**
 * Your "I'm riding" message: Nova sends it when you say "send the busy message" or "tell them I'm riding"
 * after she reads you a message. {name} becomes your name.
 */
@Composable
private fun BusyReplyEditor(status: SetupStatus, actions: NovaActions) {
    var text by remember(status.busyReplyTemplate) { mutableStateOf(status.busyReplyTemplate) }
    Group {
        Column(Modifier.padding(16.dp)) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                minLines = 3,
                shape = MaterialTheme.shapes.medium,
                colors = novaTextFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )
            Gap(12.dp)
            Row {
                PrimaryButton(
                    "Save",
                    { actions.saveBusyReply(text) },
                    Modifier.weight(1f),
                    enabled = text.isNotBlank() && text != status.busyReplyTemplate,
                )
                Spacer(Modifier.width(10.dp))
                SecondaryButton("Use the default", { actions.saveBusyReply(null) }, Modifier.weight(1f))
            }
            Gap(12.dp)
            Text("THEY'LL GET", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.faint)
            Text(status.busyReplyPreview, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
        }
    }
}
