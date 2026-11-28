package com.supernova.assistant.core

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import com.supernova.assistant.ui.SetupStatus
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * "Send a report": when something goes wrong on a friend's phone, there's no USB cable to read its log,
 * so this puts the event log and how Nova is set up into one text file and shares it through any app
 * (WhatsApp, email…). It holds what the log holds (what was said to Nova, who messaged or called) and
 * never the AI keys. Only the newest report is kept, in the app's cache.
 */
object Report {
    /** The newest part of the log: a day or two of use, and small enough to send on WhatsApp. */
    private const val MAX_LOG_LINES = 5000

    fun write(context: Context, status: SetupStatus): File {
        val dir = File(context.cacheDir, "reports").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val now = LocalDateTime.now()
        val file = File(dir, "SuperNova-report-${now.format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmm"))}.txt")
        val log = File(context.filesDir, "lab-log.txt").takeIf { it.exists() }?.let { tail(it, MAX_LOG_LINES) }.orEmpty()
        fun yes(on: Boolean) = if (on) "yes" else "no"
        file.bufferedWriter().use { out ->
            out.appendLine("SuperNova report, ${now.format(DateTimeFormatter.ofPattern("EEE d MMM yyyy, HH:mm", Locale.ENGLISH))}")
            out.appendLine("App: ${version(context)}")
            out.appendLine("Phone: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            out.appendLine("Nova: ${if (NovaService.running.value) "on" else "off"}; headsets connected: ${status.headsets.ifEmpty { listOf("none") }.joinToString()}")
            out.appendLine(
                "Setup: permissions still missing: ${status.missingPermissions.ifEmpty { listOf("none") }.joinToString()}; " +
                    "notification access ${yes(status.notificationAccess)}; battery unrestricted ${yes(status.batteryUnrestricted)}; " +
                    "display over other apps ${yes(status.overOtherApps)}",
            )
            out.appendLine(
                "Settings: \"Hey Nova\" ${yes(status.wakeWord)}, through the headset ${yes(status.headsetWake)}, " +
                    "Gemini Live voice ${yes(status.liveVoice)}, say who's calling ${yes(status.announceCalls)}, " +
                    "answer calls by voice ${yes(status.answerCallsByVoice)}",
            )
            out.appendLine("AI keys saved (a report never has the keys themselves): " + status.aiKeys.entries.joinToString { "${it.key} ${yes(it.value)}" })
            out.appendLine()
            out.appendLine("Event log, the newest ${log.size} lines (the phone's times, without dates):")
            log.forEach { out.appendLine(it) }
        }
        EventLog.add("REPORT", "Report written: ${log.size} log lines, ${file.length() / 1024} KB")
        return file
    }

    /** Android's share sheet with the report attached. */
    fun shareIntent(context: Context, file: File): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.reports", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "SuperNova report")
            putExtra(Intent.EXTRA_TEXT, "SuperNova report from ${Build.MODEL}")
            clipData = ClipData.newRawUri(file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, "Send the SuperNova report")
    }

    private fun version(context: Context): String = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        "${info.versionName} (${info.longVersionCode})"
    }.getOrDefault("unknown")

    private fun tail(file: File, lines: Int): List<String> {
        val kept = ArrayDeque<String>(lines)
        file.useLines { all ->
            all.forEach {
                if (kept.size == lines) kept.removeFirst()
                kept.addLast(it)
            }
        }
        return kept.toList()
    }
}
