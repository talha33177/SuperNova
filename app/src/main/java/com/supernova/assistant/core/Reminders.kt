package com.supernova.assistant.core

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.app.Notification
import com.supernova.assistant.MainActivity
import com.supernova.assistant.R
import com.supernova.brain.TimeWords
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** A reminder or timer: [at] is when it goes off (milliseconds since 1970). */
data class Reminder(val id: Int, val at: Long, val text: String, val timer: Boolean)

/**
 * Nova's reminders and timers, kept on the phone and set as real alarms, so they go off with the
 * phone locked and even when Nova mode is off. With a headset connected Nova says them; there's
 * always a notification too.
 */
object Reminders {
    private const val PREFS = "reminders"
    private const val KEY = "list"
    private const val CHANNEL = "reminders"
    const val EXTRA_ID = "id"

    @Synchronized
    fun all(context: Context): List<Reminder> {
        val json = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(json)
            List(array.length()) { i ->
                val o = array.getJSONObject(i)
                Reminder(o.getInt("id"), o.getLong("at"), o.getString("text"), o.optBoolean("timer"))
            }
        }.getOrDefault(emptyList()).sortedBy { it.at }
    }

    @Synchronized
    private fun save(context: Context, list: List<Reminder>) {
        val array = JSONArray()
        list.forEach { array.put(JSONObject().put("id", it.id).put("at", it.at).put("text", it.text).put("timer", it.timer)) }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, array.toString()).apply()
    }

    fun add(context: Context, at: Long, text: String, timer: Boolean): Reminder {
        val list = all(context)
        val reminder = Reminder((list.maxOfOrNull { it.id } ?: 0) + 1, at, text, timer)
        save(context, list + reminder)
        schedule(context, reminder)
        EventLog.add("REMINDER", "Set: ${describe(reminder)}")
        return reminder
    }

    fun remove(context: Context, id: Int): Reminder? {
        val list = all(context)
        val gone = list.firstOrNull { it.id == id } ?: return null
        save(context, list - gone)
        return gone
    }

    /** Cancels reminders whose text mentions [about] ("fuel" cancels "buy fuel"); returns the ones cancelled. */
    fun cancelMatching(context: Context, about: String): List<Reminder> {
        val words = about.lowercase().split(Regex("\\W+")).filter { it.length > 2 && it !in setOf("the", "my", "for", "about") }
        val list = all(context)
        val gone = list.filter { r -> words.isNotEmpty() && words.any { it in r.text.lowercase() } }
            .ifEmpty { if (about.contains("timer", ignoreCase = true)) list.filter { it.timer } else emptyList() }
        if (gone.isEmpty()) return emptyList()
        val alarms = context.getSystemService(AlarmManager::class.java)
        gone.forEach { alarms.cancel(alarmIntent(context, it)) }
        save(context, list - gone.toSet())
        return gone
    }

    /** Cancels every reminder and timer; returns how many there were. */
    fun cancelAll(context: Context): Int {
        val list = all(context)
        val alarms = context.getSystemService(AlarmManager::class.java)
        list.forEach { alarms.cancel(alarmIntent(context, it)) }
        save(context, emptyList())
        return list.size
    }

    /** After the phone restarts, Android forgets alarms: set them again (and drop ones that were missed long ago). */
    fun rescheduleAll(context: Context) {
        val now = System.currentTimeMillis()
        val (keep, missed) = all(context).partition { it.at > now - 60 * 60_000 }
        save(context, keep)
        keep.forEach { schedule(context, it.copy(at = maxOf(it.at, now + 5_000))) }
        if (missed.isNotEmpty()) EventLog.add("REMINDER", "Dropped ${missed.size} reminders missed while the phone was off")
    }

    private fun schedule(context: Context, reminder: Reminder) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val intent = alarmIntent(context, reminder)
        if (alarms.canScheduleExactAlarms()) {
            val show = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            alarms.setAlarmClock(AlarmManager.AlarmClockInfo(reminder.at, show), intent)
        } else {
            // Without permission for exact alarms, Android may run it a few minutes late.
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, reminder.at, intent)
        }
    }

    private fun alarmIntent(context: Context, reminder: Reminder): PendingIntent = PendingIntent.getBroadcast(
        context,
        reminder.id,
        Intent(context, ReminderReceiver::class.java).putExtra(EXTRA_ID, reminder.id),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** What Nova says when it goes off. */
    fun announcement(reminder: Reminder): String =
        if (reminder.timer) "Time's up! ${reminder.text}" else "Reminder: ${reminder.text.ensureEnd()}"

    /** "at 6 PM: buy fuel", "tomorrow at 7 AM: …", "a timer, 4 minutes left" */
    fun describe(reminder: Reminder): String {
        val zone = ZoneId.systemDefault()
        if (reminder.timer) {
            val left = ((reminder.at - System.currentTimeMillis()) / 60_000).coerceAtLeast(0) + 1
            return "a timer with $left minute${if (left == 1L) "" else "s"} left"
        }
        val time = Instant.ofEpochMilli(reminder.at).atZone(zone)
        val day = when (time.toLocalDate()) {
            LocalDate.now(zone) -> ""
            LocalDate.now(zone).plusDays(1) -> "tomorrow "
            else -> "on ${time.dayOfWeek.name.lowercase().replaceFirstChar(Char::uppercaseChar)} "
        }
        return "${day}at ${TimeWords.clock(time.hour, time.minute)}: ${reminder.text}"
    }

    /** A notification that opens [intent] when tapped (for example Google Maps directions). */
    fun notifyAction(context: Context, title: String, text: String, intent: Intent) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Reminders and timers", NotificationManager.IMPORTANCE_HIGH))
        val tap = PendingIntent.getActivity(context, 7, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(tap)
            .setAutoCancel(true)
            .build()
        runCatching { manager.notify(900, notification) }
    }

    fun notify(context: Context, reminder: Reminder) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Reminders and timers", NotificationManager.IMPORTANCE_HIGH),
        )
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(if (reminder.timer) "Time's up" else "Reminder")
            .setContentText(reminder.text)
            .setCategory(if (reminder.timer) Notification.CATEGORY_ALARM else Notification.CATEGORY_REMINDER)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { manager.notify(1000 + reminder.id, notification) }
    }

    private fun String.ensureEnd() = trim().let { if (it.lastOrNull() in listOf('.', '!', '?')) it else "$it." }
}

/** An alarm went off: show it, and let Nova say it. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val reminder = Reminders.remove(context, intent.getIntExtra(Reminders.EXTRA_ID, -1)) ?: return
        EventLog.add("REMINDER", "Going off: ${reminder.text}")
        Reminders.notify(context, reminder)
        NovaService.remind(Reminders.announcement(reminder))
    }
}

/** After a restart: set the reminders' alarms again. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            val afterRestart = intent.action == Intent.ACTION_BOOT_COMPLETED
            Reminders.rescheduleAll(context)
            // You had Nova on: start her again, so a restart or an update doesn't leave her off.
            // Only after a phone restart: after an app update Android gives a background start no mic at
            // all, so Nova would look on but be deaf. Open the app once after an update.
            if (afterRestart && NovaSettings.novaOn(context)) {
                runCatching { NovaService.start(context, afterRestart = true) }
                    .onSuccess { EventLog.add("NOVA", "Started Nova again after ${if (intent.action == Intent.ACTION_BOOT_COMPLETED) "a restart" else "an update"}") }
                    .onFailure { EventLog.add("NOVA", "Couldn't start Nova by herself: ${it.message}") }
            }
        }
    }
}

/** When "at 6 PM" (already worked out by the brain as today or tomorrow) happens, in milliseconds. */
fun reminderMillis(hour: Int, minute: Int, dayOffset: Int): Long =
    LocalDate.now().plusDays(dayOffset.toLong()).atTime(hour, minute).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
