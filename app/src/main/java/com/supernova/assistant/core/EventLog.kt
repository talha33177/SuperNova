package com.supernova.assistant.core

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class LogEntry(val id: Long, val time: String, val tag: String, val message: String)

/**
 * The lab's event log. Every entry is shown on screen, written to logcat (tag "NovaLab") and
 * appended to files/lab-log.txt, so it can be read from the PC with adb after a ride.
 */
object EventLog {
    private const val MAX_ON_SCREEN = 300
    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private val _entries = MutableStateFlow<List<LogEntry>>(emptyList())
    val entries: StateFlow<List<LogEntry>> = _entries.asStateFlow()
    private var file: File? = null
    private var nextId = 0L

    fun init(context: Context) {
        file = File(context.filesDir, "lab-log.txt")
    }

    @Synchronized
    fun add(tag: String, message: String) {
        val entry = LogEntry(nextId++, timeFormat.format(Date()), tag, message)
        Log.i("NovaLab", "[$tag] $message")
        _entries.value = (listOf(entry) + _entries.value).take(MAX_ON_SCREEN)
        runCatching { file?.appendText("${entry.time} [$tag] $message\n") }
    }

    @Synchronized
    fun clear() {
        _entries.value = emptyList()
        runCatching { file?.writeText("") }
    }
}
