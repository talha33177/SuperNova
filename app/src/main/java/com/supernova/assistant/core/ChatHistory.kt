package com.supernova.assistant.core

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * One line of a conversation with Nova, spoken or typed.
 * [via] is the AI service that answered, if any. A [note] is a small line such as "Remembered: …".
 * [fromInbox] marks Nova reading out messages people sent you: shown here, but never passed to the AI later.
 */
data class ChatLine(
    val fromNova: Boolean,
    val text: String,
    val at: Long = System.currentTimeMillis(),
    val via: String? = null,
    val typed: Boolean = false,
    val note: Boolean = false,
    val fromInbox: Boolean = false,
) {
    /** "18:27" today, "26 Nov, 18:27" before that. */
    val time: String
        get() {
            val day = Calendar.getInstance().apply { timeInMillis = at }
            val today = Calendar.getInstance()
            val sameDay = day.get(Calendar.YEAR) == today.get(Calendar.YEAR) && day.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR)
            return SimpleDateFormat(if (sameDay) "HH:mm" else "d MMM, HH:mm", Locale.ENGLISH).format(Date(at))
        }
}

/**
 * Everything you and Nova said, by voice or typed, kept only on this phone (files/chat-history.json),
 * so the conversation is still there after a restart, and so Nova remembers earlier conversations.
 */
object ChatHistory {
    private const val KEEP = 500
    private val _lines = MutableStateFlow<List<ChatLine>>(emptyList())
    val lines: StateFlow<List<ChatLine>> = _lines.asStateFlow()
    private var file: File? = null
    private val writer = Executors.newSingleThreadExecutor()

    fun init(context: Context) {
        val f = File(context.filesDir, "chat-history.json")
        file = f
        _lines.value = runCatching { parse(f.readText()) }.getOrDefault(emptyList())
    }

    @Synchronized
    fun add(line: ChatLine) {
        if (line.text.isBlank()) return
        _lines.value = (_lines.value + line).takeLast(KEEP)
        save()
    }

    @Synchronized
    fun clear() {
        _lines.value = emptyList()
        save()
    }

    /**
     * The end of the conversation before [before] (epoch ms), for the AI: up to [maxLines] lines from the
     * last two weeks and about [maxChars] characters, oldest first, like "[Wed 26 Nov 18:27] User: …".
     * Notes and other people's messages read aloud are left out.
     */
    fun forAi(before: Long, maxLines: Int = 40, maxChars: Int = 4_000, skipDays: Set<java.time.LocalDate> = emptySet()): List<String> {
        val since = before - 14L * 24 * 60 * 60_000
        val dayAgo = before - 24L * 60 * 60_000
        val stamp = SimpleDateFormat("EEE d MMM HH:mm", Locale.ENGLISH)
        val picked = ArrayDeque<String>()
        var chars = 0
        for (line in _lines.value.asReversed()) {
            if (line.at >= before || line.note || line.fromInbox) continue
            // Older days the diary covers reach the AI as diary entries instead, which keeps her quick.
            if (line.at < dayAgo && localDate(line.at) in skipDays) continue
            if (line.at < since || picked.size >= maxLines) break
            val text = line.text.replace(Regex("\\s+"), " ").let { if (it.length > 300) it.take(300) + "…" else it }
            val entry = "[${stamp.format(Date(line.at))}] ${if (line.fromNova) "Nova" else "User"}: $text"
            if (chars + entry.length > maxChars) break
            picked.addFirst(entry)
            chars += entry.length
        }
        return picked.toList()
    }

    /** Everything said in conversations (not notes, not other people's messages), for the diary and for looking back. */
    fun pastLines(): List<com.supernova.brain.PastLine> = _lines.value
        .filter { !it.note && !it.fromInbox && it.text.isNotBlank() }
        .map { com.supernova.brain.PastLine(java.time.LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(it.at), java.time.ZoneId.systemDefault()), it.fromNova, it.text) }

    private fun localDate(epochMs: Long): java.time.LocalDate =
        java.time.Instant.ofEpochMilli(epochMs).atZone(java.time.ZoneId.systemDefault()).toLocalDate()

    private fun save() {
        val f = file ?: return
        val snapshot = _lines.value
        writer.execute {
            runCatching {
                val array = JSONArray()
                snapshot.forEach { line ->
                    array.put(
                        JSONObject()
                            .put("nova", line.fromNova)
                            .put("text", line.text)
                            .put("at", line.at)
                            .apply {
                                line.via?.let { put("via", it) }
                                if (line.typed) put("typed", true)
                                if (line.note) put("note", true)
                                if (line.fromInbox) put("inbox", true)
                            },
                    )
                }
                val temp = File(f.parentFile, f.name + ".tmp")
                temp.writeText(array.toString())
                temp.renameTo(f) || run { f.writeText(array.toString()); true }
            }.onFailure { EventLog.add("CHAT", "Couldn't save the chat: ${it.message}") }
        }
    }

    private fun parse(json: String): List<ChatLine> {
        val array = JSONArray(json)
        return List(array.length()) { i ->
            val o = array.getJSONObject(i)
            ChatLine(
                fromNova = o.getBoolean("nova"),
                text = o.getString("text"),
                at = o.getLong("at"),
                via = o.optString("via").takeIf { it.isNotEmpty() },
                typed = o.optBoolean("typed"),
                note = o.optBoolean("note"),
                fromInbox = o.optBoolean("inbox"),
            )
        }
    }
}
