package com.supernova.assistant.ui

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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.supernova.assistant.R
import com.supernova.assistant.core.EventLog
import com.supernova.assistant.core.LogEntry
import com.supernova.assistant.core.NovaService

/** Tests for a new phone or headset, and the event log. */
@Composable
fun DiagnosticsScreen(running: Boolean, log: List<LogEntry>, actions: NovaActions, onBack: () -> Unit) {
    var number by rememberSaveable { mutableStateOf("") }
    val scheme = MaterialTheme.colorScheme

    @Composable
    fun TestRow(title: String, test: NovaService.Test, extra: String? = null, enabled: Boolean = running) {
        ListRow(
            title,
            summary = if (running) null else "Turn Nova on first",
            onClick = if (enabled) ({ actions.runTest(test, extra) }) else null,
        ) { NovaIcon(R.drawable.ic_play_arrow, tint = if (enabled) scheme.primary else scheme.faint) }
    }

    Scaffold(
        containerColor = scheme.background,
        topBar = { TopBar("Diagnostics", onBack = onBack, subtitle = if (running) "Nova is on · tests work with the phone locked" else "Nova is off") },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp),
        ) {
            item {
                Column {
                    if (!running) {
                        Gap(8.dp)
                        PrimaryButton("Turn Nova on", actions.startNova, Modifier.fillMaxWidth(), icon = R.drawable.ic_power_settings_new)
                    }
                    SectionLabel("Something wrong?")
                    GroupOf(
                        listOf<@Composable () -> Unit>({
                            ListRow("Send a report", summary = "The event log, as a file, through WhatsApp or email", onClick = actions.sendReport) {
                                NovaIcon(R.drawable.ic_share, tint = scheme.primary)
                            }
                        }),
                        inset = 16.dp,
                    )
                    Footnote(
                        "It has what the log below has: what you said to Nova, who messaged or called, and how she's set up. " +
                            "Never your AI keys. You choose who gets it.",
                    )
                    SectionLabel("“Hey Nova”")
                    GroupOf(
                        listOf<@Composable () -> Unit>(
                            { TestRow("Count “Hey Nova” for a minute", NovaService.Test.WAKE_COUNT) },
                            { TestRow("The same with the phone's plain mic", NovaService.Test.WAKE_COUNT_PLAIN) },
                        ),
                        inset = 16.dp,
                    )
                    Footnote(
                        "Say it 10 times, a few seconds apart, the way you would on the bike. Nova beeps for each one she " +
                            "hears, then tells you the count. The whole minute is recorded, so every missed one can be checked. " +
                            "Without a headset, run both tests in the same place: the second uses the phone's mic without its " +
                            "call processing, to see which hears you better.",
                    )
                    SectionLabel("Headset")
                    GroupOf(
                        listOf<@Composable () -> Unit>({ TestRow("Send button presses to this app", NovaService.Test.TAKE_BUTTONS) }),
                        inset = 16.dp,
                    )
                    Footnote("Then press or tap the headset's main button 2 or 3 times (never hold it). What arrives shows in the log.")
                    SectionLabel("Locked-phone tests")
                    GroupOf(
                        listOf<@Composable () -> Unit>(
                            { TestRow("Record from the mic (5 s)", NovaService.Test.RECORD) },
                            { TestRow("Keep the mic link open (30 s)", NovaService.Test.MIC_LINK) },
                            { TestRow("Speech recognizer", NovaService.Test.SPEECH) },
                            { TestRow("Voice through the music audio", NovaService.Test.VOICE_MEDIA) },
                            { TestRow("Voice through the call audio", NovaService.Test.VOICE_CALL) },
                        ),
                        inset = 16.dp,
                    )
                    Footnote("Each starts 10 seconds after you tap it, with a beep, so you can lock the phone first.")
                    SectionLabel("Call test")
                    Group {
                        Column(Modifier.padding(16.dp)) {
                            OutlinedTextField(
                                value = number,
                                onValueChange = { number = it },
                                placeholder = { Text("Phone number") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                shape = MaterialTheme.shapes.medium,
                                colors = novaTextFieldColors(),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Gap(12.dp)
                            SecondaryButton(
                                "Call this number",
                                { actions.runTest(NovaService.Test.CALL, number) },
                                Modifier.fillMaxWidth(),
                                enabled = running && number.isNotBlank(),
                            )
                        }
                    }
                    SectionLabel("Your music app")
                    Row {
                        RingIconButton(R.drawable.ic_skip_previous, "Previous", actions.musicPrevious)
                        Spacer(Modifier.width(12.dp))
                        RingIconButton(R.drawable.ic_play_arrow, "Play or pause", actions.musicPlayPause, filled = true)
                        Spacer(Modifier.width(12.dp))
                        RingIconButton(R.drawable.ic_skip_next, "Next", actions.musicNext)
                    }
                    SectionLabel("Event log") {
                        TextButton(onClick = { EventLog.clear() }) { Text("Clear", style = MaterialTheme.typography.titleSmall) }
                    }
                }
            }
            item {
                Group {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                        if (log.isEmpty()) Text("Nothing yet.", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                        log.take(LOG_LINES).forEach { entry ->
                            Text(
                                "${entry.time.substringBefore('.')}  ${entry.tag}  ${entry.message}",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.5.sp,
                                lineHeight = 15.sp,
                                color = scheme.onSurfaceVariant,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** The newest log lines shown here (the full log is in files/lab-log.txt). */
private const val LOG_LINES = 150
