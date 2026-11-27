package com.supernova.assistant.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.supernova.assistant.core.ChatLine
import com.supernova.assistant.core.NovaService

/**
 * Chat with Nova by typing: the same Nova, brain and memory as when you talk to her. Telling her
 * things here ("my office ends at 6:30 now") updates her memory, and each change shows as a note.
 * Spoken conversations show here too (marked 🎙), so it's the whole history.
 */
@Composable
fun ChatScreen(actions: NovaActions, onBack: () -> Unit) {
    val lines by NovaService.chat.collectAsState()
    val thinking by NovaService.thinking.collectAsState()
    var draft by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()
    // The list is upside down (newest at the bottom), so item 0 is the newest line: keep it in view.
    LaunchedEffect(lines.size, thinking) { listState.animateScrollToItem(0) }

    fun send() {
        if (draft.isBlank() || thinking) return
        actions.sendChat(draft.trim())
        draft = ""
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                FilledTonalButton(onClick = onBack, shape = CircleShape) { Text("‹") }
                Box(Modifier.size(12.dp))
                Column {
                    GradientTitle("Chat with Nova")
                    Text(
                        "Same Nova, same memory. Tell her things to remember.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        placeholder = { Text("Message Nova…") },
                        maxLines = 4,
                        shape = RoundedCornerShape(22.dp),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { send() }),
                        modifier = Modifier.weight(1f),
                    )
                    Box(Modifier.size(8.dp))
                    Button(onClick = ::send, enabled = draft.isNotBlank() && !thinking, shape = CircleShape) { Text("➤") }
                }
            }
        },
    ) { padding ->
        LazyColumn(
            state = listState,
            reverseLayout = true,
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (thinking) item { TypingBubble() }
            items(lines.asReversed()) { line -> if (line.note) NoteLine(line) else ChatBubble(line) }
            if (lines.isEmpty()) item { ChatIdeas(onPick = { draft = it }) }
        }
    }
}

/** Things to type, so it's clear what the chat is for. Tapping one puts it in the box to finish. */
@Composable
private fun ChatIdeas(onPick: (String) -> Unit) {
    Section("Tell Nova about you", icon = "💜") {
        Hint("She remembers what you tell her, by voice or here. Tap an idea to start.")
        listOf(
            "My name is ",
            "Remember that my office is in ",
            "My office usually ends at 6 PM",
            "My bike is a Bajaj Pulsar N160",
            "What do you know about me?",
            "What did we talk about yesterday?",
        ).forEach { idea ->
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth().clickable { onPick(idea) },
            ) {
                Text(
                    "\"${idea.trim()}${if (idea.endsWith(' ')) " …" else ""}\"",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }
        }
    }
}

@Composable
private fun TypingBubble() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        NovaOrb(OrbState.LISTENING, size = 28.dp, onClick = {})
        Box(Modifier.size(6.dp))
        Text("Nova is typing…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** "💜 Remembered: My office is in Gulshan": what changed in Nova's memory. */
@Composable
internal fun NoteLine(line: ChatLine) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
            Text(
                "${line.text}  ·  ${line.time}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            )
        }
    }
}

/** One line of the conversation: Nova on the left, you on the right. Spoken lines are marked 🎙. */
@Composable
internal fun ChatBubble(line: ChatLine) {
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
                    listOfNotNull(line.time, "🎙".takeIf { !line.typed }, line.via).joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.End),
                )
            }
        }
    }
}
