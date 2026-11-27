package com.supernova.assistant.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.RadioButton
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.supernova.assistant.core.NovaSettings
import com.supernova.assistant.core.NovaVoice

@Composable
fun SettingsScreen(status: SetupStatus, actions: NovaActions, onBack: () -> Unit, onOpenDiagnostics: () -> Unit) {
    Scaffold { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilledTonalButton(onClick = onBack, shape = CircleShape) { Text("‹") }
                    Box(Modifier.size(12.dp))
                    GradientTitle("Settings")
                }
            }
            item {
                Section("Live voice (test)", icon = "⚡", collapsible = true, startOpen = true, summary = if (status.liveVoice) "On: ${status.liveVoiceName}" else "Off") {
                    SwitchRow("Talk through Gemini Live", status.liveVoice, actions.setLiveVoice)
                    Hint(
                        "Your voice goes straight to Google's Gemini Live and Nova answers in a natural Gemini voice, usually " +
                            "faster, and you can talk over her to interrupt. Uses your Gemini key and the internet. If it " +
                            "can't connect, Nova talks the normal way. The log shows how fast each answer was.",
                    )
                    if (status.liveVoice) {
                        if (status.aiKeys["Gemini"] != true) StatusLine(false, "Add a Gemini key under AI answers first")
                        Hint("Her Gemini voice:")
                        com.supernova.assistant.core.LiveSession.VOICES.forEach { name ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth().clickable { actions.chooseLiveVoice(name) },
                            ) {
                                RadioButton(selected = name == status.liveVoiceName, onClick = { actions.chooseLiveVoice(name) })
                                Text(name)
                            }
                        }
                    }
                }
            }
            item {
                Section("Talking to Nova", icon = "🎙", collapsible = true, startOpen = true, summary = "Hey Nova, headset mic, greetings") {
                    SwitchRow("Listen for \"Hey Nova\"", status.wakeWord, actions.setWakeWord)
                    Hint(
                        "Uses the phone's mic while Nova is on. The phrase is detected on the phone, offline; " +
                            "nothing is recorded or sent anywhere until you call her.",
                    )
                    if (status.wakeWord) {
                        SwitchRow("Hear \"Hey Nova\" through the headset", status.headsetWake, actions.setHeadsetWake)
                        Hint(
                            "Smart mode: with a Bluetooth headset or helmet connected and no music playing, Nova " +
                                "listens through its mic, so you don't need the button. While music plays, she " +
                                "listens through the phone's mic instead, so your music keeps its full quality; the " +
                                "headset button works too. Listening through the headset uses a little more of its battery.",
                        )
                        if (status.headsetWake) {
                            SwitchRow("Keep listening through the headset during music", status.keepHeadsetDuringMusic, actions.setKeepHeadsetDuringMusic)
                            Hint(
                                "Off (normal): while music plays, \"Hey Nova\" listens through the phone's mic, which can't hear " +
                                    "you in a helmet; press the headset button twice instead. On: \"Hey Nova\" works during music " +
                                    "too, but the music sounds like a phone call while Nova is on.",
                            )
                        }
                    }
                    if (status.wakeWord) {
                        SwitchRow("Sleep when no headset is connected", status.sleepWithoutHeadset, actions.setSleepWithoutHeadset)
                        Hint(
                            "Off (normal): without a headset, \"Hey Nova\" works through the phone's mic. On: to save " +
                                "battery, Nova doesn't listen while no headset or earbuds are connected, and wakes up when " +
                                "one connects (you can still tap Talk to Nova).",
                        )
                    }
                    SwitchRow("Ride briefing when the headset connects", status.rideBriefing, actions.setRideBriefing)
                    Hint(
                        "When your helmet or earbuds connect (at most every 2 hours), Nova tells you in a few sentences what " +
                            "matters: the weather and rain coming, missed calls, new messages, your next calendar event and reminder, " +
                            "and low battery.",
                    )
                    SwitchRow("Heads-ups while riding", status.headsUps, actions.setHeadsUps)
                    Hint(
                        "With a headset connected, Nova tells you by herself when rain is likely within the hour, when an event " +
                            "on your calendar starts within 15 minutes, and when the phone's battery drops to 15 %. Once each, " +
                            "never in the middle of a conversation.",
                    )
                    SwitchRow("Record ride motion", status.rideRecorder, actions.setRideRecorder)
                    Hint(
                        "While a headset is connected, Nova notes once a second how the phone moves (bumps, hard braking, falls) " +
                            "and your speed when Maps knows it, but never where you are. It stays on the phone for a week, to build " +
                            "crash detection from real rides later. It never alerts anyone.",
                    )
                    SwitchRow("Always use the full greeting", status.fullGreeting, actions.setFullGreeting)
                    Hint("When off, Nova greets you once a day, the first time you call her. The rest of the time she just beeps and listens, so she's ready instantly.")
                }
            }
            item {
                Section("Nova's voice", icon = "🗣", collapsible = true, summary = "Voice and style: ${status.voiceStyle}") {
                    if (status.voices.isEmpty()) {
                        Hint(
                            "Loading voices… If none appear, install \"Speech Services by Google\" from the Play Store.",
                        )
                    }
                    run {
                        Hint("Style: a slightly higher voice sounds brighter and cuter. Tap to hear it.")
                        NovaVoice.styles.forEach { (style, _) ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth().clickable { actions.chooseVoiceStyle(style) },
                            ) {
                                RadioButton(selected = style == status.voiceStyle, onClick = { actions.chooseVoiceStyle(style) })
                                Text(style)
                            }
                        }
                        Hint("Voice: tap one to hear it. ⭐ marks the most natural ones. All female, all work offline.")
                        status.voices.forEach { choice ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth().clickable { actions.chooseVoice(choice.name) },
                            ) {
                                RadioButton(selected = choice.name == status.voiceName, onClick = { actions.chooseVoice(choice.name) })
                                Text(choice.label)
                            }
                        }
                    }
                    Hint(
                        "More voices: download English (United Kingdom), (India) and (Australia) on Google's screen, " +
                            "then come back. Their female voices appear here.",
                    )
                    WideButton("Get more voices", onClick = actions.getMoreVoices)
                }
            }
            item {
                Section("Headset button", icon = "🎧", collapsible = true, summary = if (status.redialCatcher) "Pressing twice wakes Nova" else "Not set up") {
                    StatusLine(status.redialCatcher, "Pressing twice wakes Nova")
                    Hint(
                        "Many headsets, like your helmet, redial your last call when you press the main button twice. " +
                            "With this allowed, Nova catches that redial before it dials and answers you instead. " +
                            "Only while Nova is on and the phone is locked.",
                    )
                    if (!status.redialCatcher) WideButton("Allow", onClick = actions.allowRedialCatcher)
                }
            }
            item {
                Section("Emergency", icon = "🆘", collapsible = true, summary = if (status.emergencyContacts.isEmpty()) "No emergency contacts yet" else status.emergencyContacts.joinToString()) {
                    Hint(
                        "Say \"emergency\", \"help me\" or \"I've had an accident\". Nova asks once, and if you say yes or " +
                            "can't answer, she texts your location to these people and calls the first one.",
                    )
                    if (status.emergencyContacts.isEmpty()) {
                        StatusLine(false, "No emergency contacts yet")
                        Hint("To add one, say: \"Hey Nova, add Ammu as my emergency contact\" (up to 5).")
                    } else {
                        status.emergencyContacts.forEachIndexed { i, name ->
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                Text(if (i == 0) "$name (texted and called)" else "$name (texted)", modifier = Modifier.weight(1f))
                                TextButton(onClick = { actions.removeEmergencyContact(name) }) { Text("✕") }
                            }
                        }
                        Hint("Add more by voice: \"add … as my emergency contact\".")
                    }
                }
            }
            item {
                Section("What Nova knows about you", icon = "💜", collapsible = true, summary = "${status.memoryFacts.size} things remembered") {
                    if (status.memoryFacts.isEmpty()) {
                        Hint(
                            "Nothing yet. Tell her things like \"my name is…\", \"remember that my office is in Gulshan\" " +
                                "or \"say my name as …\". With an AI key, she also notices things you mention.",
                        )
                    } else {
                        Hint("She remembers these, and uses them to answer you. Kept only on this phone. Tap ✕ to forget one.")
                        status.memoryFacts.asReversed().forEach { fact ->
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                Text(fact, modifier = Modifier.weight(1f))
                                TextButton(onClick = { actions.forgetFact(fact) }) { Text("✕") }
                            }
                        }
                        WideButton("Forget everything", onClick = actions.forgetAllFacts)
                    }
                    val chatLines by com.supernova.assistant.core.NovaService.chat.collectAsState()
                    Hint(
                        "She also remembers your recent conversations, spoken and typed (${chatLines.size} lines, kept only on " +
                            "this phone). Your AI service sees the last part of them when she answers, so she can pick up " +
                            "where you left off. Messages she read out to you aren't included.",
                    )
                    if (chatLines.isNotEmpty()) WideButton("Clear conversation history", onClick = actions.clearChat)
                    Hint(
                        "Her diary: once a day is over, a few lines about what mattered in your conversations, so she " +
                            "remembers earlier days without reading them all every time. Kept only on this phone; your AI " +
                            "service writes each day's lines from that day's conversation.",
                    )
                    status.diary.take(7).forEach { line -> Text(line, style = MaterialTheme.typography.bodySmall) }
                    if (status.diary.isNotEmpty()) WideButton("Forget the diary", onClick = actions.clearDiary)
                }
            }
            item {
                Section("Messages", icon = "💬", collapsible = true, summary = if (status.announceMessages) "Announces new personal messages" else "Announcements off") {
                    SwitchRow("Tell me about new messages", status.announceMessages, actions.setAnnounceMessages)
                    Hint(
                        "While your helmet or earbuds are connected, Nova says who a new personal WhatsApp, SMS, Messenger, " +
                            "Telegram, imo, Viber or Signal message is from and asks if she should read it. You can " +
                            "reply by voice. Group chats aren't announced; say \"read my messages\" anytime to hear them too. Messages are only read on the phone " +
                            "and never stored. Needs notification access.",
                    )
                    BusyReplyEditor(status, actions)
                }
            }
            item {
                Section("Calls", icon = "📞", collapsible = true, summary = if (status.announceCalls) "Says who's calling, SIM memory" else "SIM memory") {
                    SwitchRow("Tell me who's calling", status.announceCalls, actions.setAnnounceCalls)
                    Hint(
                        "While your helmet or earbuds are connected, Nova says who's calling over the ring (only into the " +
                            "headset) and, after a call you didn't take, offers to call back or text your busy message. " +
                            "Ask \"who called?\" anytime. Needs the call log permission.",
                    )
                    Hint("Nova asks which SIM to use the first time you call someone, then remembers it.")
                    WideButton("Forget the SIM chosen for each contact", onClick = actions.forgetSims)
                }
            }
            item {
                Section("AI answers (free)", icon = "🧠", collapsible = true, summary = status.aiKeys.filter { it.value && it.key != "TomTom" }.keys.joinToString().ifEmpty { "No key yet" }) {
                    Hint(
                        "Nova handles calls, music and the time by herself. For anything else she asks a free AI " +
                            "service. Add a key for one or more; she tries them in this order and switches by herself " +
                            "when one reaches its free limit. Keys are stored encrypted on this phone.",
                    )
                    for (service in NovaSettings.AI_SERVICES) {
                        AiKeyRow(service, saved = status.aiKeys[service] == true, actions)
                    }
                }
            }
            item {
                Section("Directions and traffic", icon = "🧭", collapsible = true, summary = if (status.aiKeys["TomTom"] == true) "Google Maps + TomTom traffic" else "Google Maps") {
                    Hint(
                        "\"Take me to Gulshan\" or \"take me home\" starts directions in Google Maps, which speaks them " +
                            "in your headset. To let Nova open Maps while the phone is locked, allow \"Display over " +
                            "other apps\" below.",
                    )
                    StatusLine(status.canOpenMaps, "Nova can open Google Maps by herself")
                    if (!status.canOpenMaps) WideButton("Allow display over other apps", onClick = actions.allowOpenMaps)
                    Hint(
                        "\"How's the traffic to Uttara?\" compares routes with live traffic and tells you the faster " +
                            "one. It needs a free TomTom key:",
                    )
                    AiKeyRow(NovaSettings.TRAFFIC_SERVICE, saved = status.aiKeys[NovaSettings.TRAFFIC_SERVICE] == true, actions)
                }
            }
            item {
                Section("Setup", icon = "🛠", collapsible = true, startOpen = !status.essentialsDone, summary = if (status.essentialsDone) "All set" else "Something needs attention") {
                    StatusLine(
                        status.missingPermissions.isEmpty(),
                        if (status.missingPermissions.isEmpty()) "Permissions granted"
                        else "Missing permissions: ${status.missingPermissions.joinToString()}",
                    )
                    StatusLine(status.notificationAccess, "Notification access (to control your music app)")
                    StatusLine(status.batteryUnrestricted, "Battery: unrestricted")
                    if (status.missingPermissions.isNotEmpty()) {
                        WideButton("Grant permissions", primary = true, onClick = actions.requestPermissions)
                    }
                    if (!status.notificationAccess) WideButton("Open notification access", onClick = actions.openNotificationAccess)
                    if (!status.batteryUnrestricted) WideButton("Allow unrestricted battery", onClick = actions.openBatterySettings)
                }
            }
            item { WideButton("Diagnostics", onClick = onOpenDiagnostics) }
        }
    }
}

private val AI_HELP = mapOf(
    "Groq" to "Fast. Free key, no card: console.groq.com/keys",
    "Gemini" to "Google's AI. Free key: aistudio.google.com/apikey",
    "OpenRouter" to "Many free models: openrouter.ai/keys",
    "TomTom" to "Live traffic, free daily allowance, no card: developer.tomtom.com (sign up, then copy the key from your dashboard)",
)

@Composable
private fun AiKeyRow(service: String, saved: Boolean, actions: NovaActions) {
    // Plain remember (not saved with the screen's state), so a typed key isn't kept anywhere else.
    var key by remember(service) { mutableStateOf("") }
    var result by remember(service) { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            service + if (saved) "  ✅ key saved" else "",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Hint(AI_HELP[service].orEmpty())
        OutlinedTextField(
            value = key,
            onValueChange = { key = it },
            label = { Text(if (saved) "Paste a new key to replace it" else "Paste your key") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    actions.saveAiKey(service, key)
                    key = ""
                    result = "Saved. Tap Test to check it."
                },
                enabled = key.isNotBlank(),
                modifier = Modifier.weight(1f),
            ) { Text("Save") }
            OutlinedButton(
                onClick = { actions.testAi(service) { result = it } },
                enabled = saved,
                modifier = Modifier.weight(1f),
            ) { Text("Test") }
            if (saved) {
                OutlinedButton(
                    onClick = {
                        actions.saveAiKey(service, null)
                        result = "Removed"
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("Remove") }
            }
        }
        result?.let { Hint(it) }
    }
}

/**
 * Your "I'm riding" message: Nova sends it when you say "send the busy message" or "tell them I'm riding"
 * after she reads you a message. {name} becomes your name.
 */
@Composable
private fun BusyReplyEditor(status: SetupStatus, actions: NovaActions) {
    var text by remember(status.busyReplyTemplate) { mutableStateOf(status.busyReplyTemplate) }
    Text("Your busy message", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    Hint(
        "After Nova reads you a message, say \"send the busy message\" or \"tell them I'm riding\" (add \"and I'll call " +
            "after 6\" if you like). She sends this to that person. Write {name} where your name goes.",
    )
    OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        label = { Text("Message") },
        modifier = Modifier.fillMaxWidth(),
        minLines = 3,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { actions.saveBusyReply(text) }, enabled = text.isNotBlank() && text != status.busyReplyTemplate, modifier = Modifier.weight(1f)) {
            Text("Save")
        }
        OutlinedButton(onClick = { actions.saveBusyReply(null) }, modifier = Modifier.weight(1f)) { Text("Use the default") }
    }
    Hint("They'll get: \"${status.busyReplyPreview}\"")
}
