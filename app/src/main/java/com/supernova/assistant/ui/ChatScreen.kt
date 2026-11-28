package com.supernova.assistant.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.supernova.assistant.R
import com.supernova.assistant.core.ChatLine

/**
 * Chat with Nova by typing: the same Nova, brain and memory as when you talk to her. Telling her things
 * here ("my office ends at 6:30 now") updates her memory, and each change shows as a note. Spoken
 * conversations show here too (with a small mic), so it's the whole history.
 */
@Composable
fun ChatScreen(lines: List<ChatLine>, thinking: Boolean, actions: NovaActions, onBack: () -> Unit) {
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
        topBar = { TopBar("Chat with Nova", onBack = onBack, subtitle = "Same Nova, same memory as by voice") },
        bottomBar = {
            Row(
                verticalAlignment = Alignment.Bottom,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background)
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 12.dp),
            ) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    placeholder = { Text("Message Nova") },
                    maxLines = 4,
                    shape = RoundedCornerShape(26.dp),
                    colors = novaTextFieldColors(),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { send() }),
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(10.dp))
                RingIconButton(
                    R.drawable.ic_send,
                    contentDescription = "Send",
                    onClick = ::send,
                    filled = true,
                    enabled = draft.isNotBlank() && !thinking,
                    modifier = Modifier.padding(bottom = 2.dp),
                )
            }
        },
    ) { padding ->
        LazyColumn(
            state = listState,
            reverseLayout = true,
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (thinking) item { Typing() }
            items(lines.asReversed()) { line -> if (line.note) NoteLine(line) else ChatBubble(line) }
            if (lines.isEmpty()) item { ChatIdeas(onPick = { draft = it }) }
        }
    }
}

/** What to type, so it's clear what the chat is for. Tapping one puts it in the box to finish. */
@Composable
private fun ChatIdeas(onPick: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 40.dp, bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        NovaMark(NovaState.ON, 76.dp)
        Gap(16.dp)
        Text("Tell Nova about you", style = MaterialTheme.typography.titleLarge)
        Gap(6.dp)
        Text(
            "She remembers what you tell her, by voice or here.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Gap(20.dp)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            listOf(
                "My name is ",
                "Remember that my office is in ",
                "My bike is a ",
                "What do you know about me?",
                "What did we talk about yesterday?",
            ).forEach { idea ->
                QuotePill(idea.trim() + if (idea.endsWith(' ')) " …" else "", onClick = { onPick(idea) })
            }
        }
    }
}

@Composable
private fun Typing() {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp)) {
        NovaMark(NovaState.LISTENING, 20.dp)
        Spacer(Modifier.width(8.dp))
        Text("Nova is thinking…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** "Remembered: My office is in Gulshan": what changed in Nova's memory. */
@Composable
internal fun NoteLine(line: ChatLine) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
            NovaIcon(R.drawable.ic_psychology, tint = MaterialTheme.colorScheme.primary, size = 16.dp)
            Spacer(Modifier.width(6.dp))
            Text(
                "${line.shownText}  ·  ${line.time}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** One line of the conversation: Nova on the left, you on the right; the time under it, and a mic if it was spoken. */
@Composable
internal fun ChatBubble(line: ChatLine) {
    val scheme = MaterialTheme.colorScheme
    val mine = !line.fromNova
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
        Text(
            line.shownText,
            style = MaterialTheme.typography.bodyLarge,
            color = if (mine) scheme.onPrimaryContainer else scheme.onSurface,
            modifier = Modifier
                .widthIn(max = 300.dp)
                .clip(
                    RoundedCornerShape(
                        topStart = 20.dp,
                        topEnd = 20.dp,
                        bottomStart = if (mine) 20.dp else 6.dp,
                        bottomEnd = if (mine) 6.dp else 20.dp,
                    ),
                )
                .background(if (mine) scheme.primaryContainer else scheme.surfaceContainerHigh)
                .padding(horizontal = 16.dp, vertical = 10.dp),
        )
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp, start = 6.dp, end = 6.dp)) {
            if (!line.typed) {
                NovaIcon(R.drawable.ic_mic, contentDescription = "Spoken", tint = scheme.faint, size = 13.dp)
                Spacer(Modifier.width(3.dp))
            }
            Text(listOfNotNull(line.time, line.via).joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = scheme.faint)
        }
    }
}
