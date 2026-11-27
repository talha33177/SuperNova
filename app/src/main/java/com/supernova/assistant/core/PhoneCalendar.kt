package com.supernova.assistant.core

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import com.supernova.brain.CalendarEvent
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Reads your calendar from Android's calendar store, where Samsung Calendar, Google Calendar and the others
 * keep their events. Only the calendars shown in your calendar app count; cancelled events and ones you
 * declined are left out. Nothing is ever written.
 */
object PhoneCalendar {
    fun hasPermission(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    /** The events that overlap [from]..[to] (the phone's local time), by start time. Empty without permission. */
    fun events(context: Context, from: LocalDateTime, to: LocalDateTime): List<CalendarEvent> {
        if (!hasPermission(context)) return emptyList()
        val zone = ZoneId.systemDefault()
        // A day wider on each side: all-day events are stored from midnight UTC, which isn't midnight in Dhaka.
        val begin = from.minusDays(1).atZone(zone).toInstant().toEpochMilli()
        val end = to.plusDays(1).atZone(zone).toInstant().toEpochMilli()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, begin)
            ContentUris.appendId(it, end)
        }.build()
        val columns = arrayOf(
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.EVENT_LOCATION,
        )
        val shown = "${CalendarContract.Instances.VISIBLE} = 1" +
            " AND (${CalendarContract.Instances.STATUS} IS NULL OR ${CalendarContract.Instances.STATUS} != ${CalendarContract.Events.STATUS_CANCELED})" +
            " AND (${CalendarContract.Instances.SELF_ATTENDEE_STATUS} IS NULL OR " +
            "${CalendarContract.Instances.SELF_ATTENDEE_STATUS} != ${CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED})"
        val found = mutableListOf<CalendarEvent>()
        runCatching {
            context.contentResolver.query(uri, columns, shown, null, "${CalendarContract.Instances.BEGIN} ASC")?.use { row ->
                while (row.moveToNext()) {
                    val allDay = row.getInt(3) == 1
                    val start = time(row.getLong(1), allDay, zone)
                    val finish = if (row.isNull(2)) start else time(row.getLong(2), allDay, zone)
                    found += CalendarEvent(
                        title = row.getString(0)?.trim().orEmpty(),
                        start = start,
                        end = maxOf(start, finish),
                        allDay = allDay,
                        location = row.getString(4)?.trim()?.takeIf { it.isNotEmpty() },
                    )
                }
            }
        }.onFailure { EventLog.add("CALENDAR", "Couldn't read the calendar: ${it.message}") }
        return found.filter { it.start < to && (it.end > from || it.start >= from) }.distinct().sortedBy { it.start }
    }

    /** All-day events are kept as midnight UTC of their day; the rest are moments, shown in local time. */
    private fun time(millis: Long, allDay: Boolean, zone: ZoneId): LocalDateTime {
        val instant = Instant.ofEpochMilli(millis)
        return if (allDay) instant.atZone(ZoneOffset.UTC).toLocalDate().atStartOfDay() else LocalDateTime.ofInstant(instant, zone)
    }
}
