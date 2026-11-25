package com.supernova.assistant.core

import android.content.Context
import com.supernova.brain.TimeWords
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** A note you dictated, and when. */
data class Note(val text: String, val time: Long)

/** Your notes ("take a note, parked on level 3"), kept only on this phone. */
object Notes {
    private fun prefs(context: Context) = context.getSharedPreferences("notes", Context.MODE_PRIVATE)

    fun all(context: Context): List<Note> = runCatching {
        val array = JSONArray(prefs(context).getString("list", "[]"))
        List(array.length()) { i -> array.getJSONObject(i).let { Note(it.getString("text"), it.getLong("time")) } }
    }.getOrDefault(emptyList())

    fun add(context: Context, text: String) {
        val list = (all(context) + Note(text, System.currentTimeMillis())).takeLast(100)
        val array = JSONArray()
        list.forEach { array.put(JSONObject().put("text", it.text).put("time", it.time)) }
        prefs(context).edit().putString("list", array.toString()).apply()
        EventLog.add("NOTE", "Saved a note")
    }

    fun clear(context: Context) = prefs(context).edit().remove("list").apply()

    /** "Today at 3 PM: parked on level 3." */
    fun spoken(note: Note): String {
        val zone = ZoneId.systemDefault()
        val time = Instant.ofEpochMilli(note.time).atZone(zone)
        val day = when (time.toLocalDate()) {
            LocalDate.now(zone) -> "Today"
            LocalDate.now(zone).minusDays(1) -> "Yesterday"
            else -> time.dayOfWeek.name.lowercase().replaceFirstChar(Char::uppercaseChar)
        }
        val text = note.text.trim().let { if (it.lastOrNull() in listOf('.', '!', '?')) it else "$it." }
        return "$day at ${TimeWords.clock(time.hour, time.minute)}: $text"
    }
}

/** Someone to alert in an emergency. */
data class EmergencyContact(val name: String, val number: String)

/** The people Nova texts (and the first one she calls) when you say "emergency". */
object EmergencyContacts {
    private fun prefs(context: Context) = context.getSharedPreferences("emergency", Context.MODE_PRIVATE)

    fun all(context: Context): List<EmergencyContact> = runCatching {
        val array = JSONArray(prefs(context).getString("list", "[]"))
        List(array.length()) { i -> array.getJSONObject(i).let { EmergencyContact(it.getString("name"), it.getString("number")) } }
    }.getOrDefault(emptyList())

    private fun save(context: Context, list: List<EmergencyContact>) {
        val array = JSONArray()
        list.forEach { array.put(JSONObject().put("name", it.name).put("number", it.number)) }
        prefs(context).edit().putString("list", array.toString()).apply()
    }

    /** Adds [contact] (once); returns false if they were already there. */
    fun add(context: Context, contact: EmergencyContact): Boolean {
        val list = all(context)
        if (list.any { it.number == contact.number }) return false
        save(context, (list + contact).take(5))
        return true
    }

    fun remove(context: Context, name: String) = save(context, all(context).filterNot { it.name == name })
}
