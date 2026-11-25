package com.supernova.assistant.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.supernova.assistant.core.EventLog
import com.supernova.assistant.core.NovaService

/** The Phase 0 tests and the event log, for checking a new phone or headset. */
@Composable
fun DiagnosticsScreen(actions: NovaActions, onBack: () -> Unit) {
    val running by NovaService.running.collectAsState()
    val log by EventLog.entries.collectAsState()
    var number by rememberSaveable { mutableStateOf("") }

    Scaffold { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onBack) { Text("‹ Back") }
                    Text("Diagnostics", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                }
            }
            item {
                Section("Nova mode", icon = "🌟") {
                    Text(if (running) "On. Tests keep working with the phone locked." else "Off. Turn it on before the tests.")
                    if (running) {
                        WideButton("Turn Nova off", onClick = actions.stopNova)
                    } else {
                        WideButton("Turn Nova on", primary = true, onClick = actions.startNova)
                    }
                }
            }
            item {
                Section("Headset buttons", icon = "🎧") {
                    Hint(
                        "Connect a headset, then press or tap its main button 2 or 3 times (never hold it). " +
                            "Everything the phone receives appears in the log below.",
                    )
                    WideButton("Send button presses to this app", enabled = running) {
                        actions.runTest(NovaService.Test.TAKE_BUTTONS, null)
                    }
                }
            }
            item {
                Section("Locked-phone tests", icon = "🔒") {
                    Hint(
                        "Each test starts 10 seconds after you tap it, with a beep, so you can lock the phone first. " +
                            "With no Bluetooth connected, they use the phone's own mic and speaker.",
                    )
                    WideButton("Record from the mic (5 s)", enabled = running) { actions.runTest(NovaService.Test.RECORD, null) }
                    WideButton("Keep the mic link open for 30 s", enabled = running) { actions.runTest(NovaService.Test.MIC_LINK, null) }
                    WideButton("Speech recognizer", enabled = running) { actions.runTest(NovaService.Test.SPEECH, null) }
                    WideButton("Voice through the music audio", enabled = running) { actions.runTest(NovaService.Test.VOICE_MEDIA, null) }
                    WideButton("Voice through the call audio", enabled = running) { actions.runTest(NovaService.Test.VOICE_CALL, null) }
                    OutlinedTextField(
                        value = number,
                        onValueChange = { number = it },
                        label = { Text("Phone number for the call test") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    WideButton("Call this number", enabled = running && number.isNotBlank()) {
                        actions.runTest(NovaService.Test.CALL, number)
                    }
                }
            }
            item {
                Section("Control your music app", icon = "🎵") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = actions.musicPrevious, modifier = Modifier.weight(1f)) { Text("Prev") }
                        OutlinedButton(onClick = actions.musicPlayPause, modifier = Modifier.weight(1f)) { Text("Play/Pause") }
                        OutlinedButton(onClick = actions.musicNext, modifier = Modifier.weight(1f)) { Text("Next") }
                    }
                }
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Log", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { EventLog.clear() }) { Text("Clear") }
                }
            }
            items(log, key = { it.id }) { entry ->
                Text(
                    "${entry.time}  ${entry.tag}  ${entry.message}",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                )
            }
        }
    }
}
