package com.supernova.assistant.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.supernova.assistant.core.ChatLine
import com.supernova.assistant.core.NovaService

/** The main screen: Nova's orb and status, anything left to set up, ideas to try, and the recent conversation. */
@Composable
fun HomeScreen(status: SetupStatus, actions: NovaActions, onOpenSettings: () -> Unit) {
    val running by NovaService.running.collectAsState()
    val talking by NovaService.talking.collectAsState()
    val chat by NovaService.chat.collectAsState()

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        GradientTitle("SuperNova")
                        Text(
                            "Your hands-free riding assistant",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    FilledTonalButton(onClick = onOpenSettings, shape = CircleShape) { Text("⚙  Settings") }
                }
            }
            item { Hero(running, talking, status, actions) }
            item { StatusChips(running, status) }
            if (!status.essentialsDone) item { SetupCard(status, actions) }
            if (status.aiKeys.filterKeys { it != "TomTom" }.values.none { it }) item { AiTipCard(onOpenSettings) }
            if (chat.isEmpty()) {
                item { TrySaying(status) }
            } else {
                item {
                    Text(
                        "Recent conversation",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                items(chat.asReversed()) { line -> ChatBubble(line) }
                item { TrySaying(status) }
            }
        }
    }
}

@Composable
private fun Hero(running: Boolean, talking: Boolean, status: SetupStatus, actions: NovaActions) {
    val state = when {
        talking -> OrbState.LISTENING
        running -> OrbState.ON
        else -> OrbState.OFF
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    ) {
        NovaOrb(state, onClick = { if (running) actions.talk() else actions.startNova() })
        val (title, detail) = when (state) {
            OrbState.LISTENING -> "I'm listening…" to "Go ahead and talk."
            OrbState.ON -> "Nova is on" to buildString {
                append(if (status.wakeWord) "Say \"Hey Nova\"" else "Tap the orb")
                if (status.redialCatcher) append(", or press your headset button twice")
                append(". Works with the phone locked.")
            }
            OrbState.OFF -> "Nova is resting" to "Turn her on to talk hands-free, even with the phone locked."
        }
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        Text(
            detail,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 320.dp),
        )
        Box(Modifier.size(4.dp))
        if (running) {
            GlowButton(if (talking) "Listening…" else "Talk to Nova", enabled = !talking, onClick = actions.talk)
            TextButton(onClick = actions.stopNova) { Text("Turn Nova off", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        } else {
            GlowButton("Turn Nova on", onClick = actions.startNova)
        }
    }
}

@Composable
private fun StatusChips(running: Boolean, status: SetupStatus) {
    val aiReady = status.aiKeys.filterKeys { it != "TomTom" }.values.any { it }
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
    ) {
        StatusChip(if (status.wakeWord) "🎙 Hey Nova" else "🎙 Voice wake off", running && status.wakeWord)
        StatusChip(if (aiReady) "🧠 AI ready" else "🧠 No AI key", aiReady)
        StatusChip(if (status.redialCatcher) "🎧 Headset button" else "🎧 Button off", status.redialCatcher)
        StatusChip(
            if (status.emergencyContacts.isEmpty()) "🆘 No SOS contact" else "🆘 ${status.emergencyContacts.size} SOS",
            status.emergencyContacts.isNotEmpty(),
        )
        if (status.aiKeys["TomTom"] == true) StatusChip("🚦 Traffic", true)
        if (status.memoryFacts.isNotEmpty()) StatusChip("💜 Knows you", true)
    }
}

@Composable
private fun SetupCard(status: SetupStatus, actions: NovaActions) {
    Section("Finish setting up", icon = "✨") {
        if (status.missingPermissions.isNotEmpty()) {
            StatusLine(false, "Allow: ${status.missingPermissions.joinToString()}")
            WideButton("Grant permissions", primary = true, onClick = actions.requestPermissions)
        }
        if (!status.notificationAccess) {
            StatusLine(false, "Notification access, for music and messages")
            WideButton("Open notification access", onClick = actions.openNotificationAccess)
        }
        if (!status.batteryUnrestricted) {
            StatusLine(false, "Unrestricted battery, so Android doesn't stop Nova")
            WideButton("Allow unrestricted battery", onClick = actions.openBatterySettings)
        }
    }
}

@Composable
private fun AiTipCard(onOpenSettings: () -> Unit) {
    Section("Let Nova answer anything", icon = "🧠") {
        Hint(
            "Add a free AI key and Nova can answer questions like \"how do I fix a flat tyre?\". " +
                "Without one she still calls, plays music, reads messages and more.",
        )
        WideButton("Add a free AI key", onClick = onOpenSettings)
    }
}

/** Example things to say, so it's easy to discover what Nova can do. */
@Composable
private fun TrySaying(status: SetupStatus) {
    val ideas = listOf(
        "📞" to "Call Ammu",
        "🎵" to "Play some music",
        "💬" to "Read my messages",
        "🌦" to "What's the weather?",
        "⏰" to "Remind me at 6 to buy fuel",
        "🧭" to "Take me home",
        "🚦" to "How's the traffic to the office?",
        "📝" to "Take a note, parked on level 3",
        "💜" to if (status.memoryFacts.isEmpty()) "My name is …" else "What do you know about me?",
        "🆘" to "Emergency",
    )
    Section("Try saying", icon = "💡", collapsible = true, startOpen = true) {
        ideas.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                pair.forEach { (emoji, phrase) ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            "$emoji  \"$phrase\"",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                        )
                    }
                }
                if (pair.size == 1) Box(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun ChatBubble(line: ChatLine) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (line.fromNova) Arrangement.Start else Arrangement.End,
        verticalAlignment = Alignment.Bottom,
    ) {
        if (line.fromNova) {
            NovaOrb(OrbState.ON, size = 28.dp, onClick = {})
            Box(Modifier.size(6.dp))
        }
        Surface(
            color = if (line.fromNova) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.primaryContainer,
            shape = RoundedCornerShape(
                topStart = 18.dp,
                topEnd = 18.dp,
                bottomStart = if (line.fromNova) 4.dp else 18.dp,
                bottomEnd = if (line.fromNova) 18.dp else 4.dp,
            ),
            modifier = Modifier.widthIn(max = 290.dp),
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 9.dp)) {
                Text(line.text, style = MaterialTheme.typography.bodyMedium)
                Text(
                    line.time + (line.via?.let { " · $it" } ?: ""),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.End),
                )
            }
        }
    }
}
