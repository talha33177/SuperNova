package com.supernova.assistant.core

import android.content.Context
import com.supernova.brain.DiaryEntry
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate

/**
 * Nova's diary of earlier days (see Diary in the brain), kept only on this phone in files/diary.json:
 * one short entry per day, for the last 90 days.
 */
object DiaryStore {
    private const val KEEP_DAYS = 90L
    private var file: File? = null

    @Volatile
    private var entries: List<DiaryEntry> = emptyList()

    fun init(context: Context) {
        val f = File(context.filesDir, "diary.json")
        file = f
        entries = runCatching { parse(f.readText()) }.getOrDefault(emptyList())
    }

    fun entries(): List<DiaryEntry> = entries

    @Synchronized
    fun put(entry: DiaryEntry) {
        val keepFrom = LocalDate.now().minusDays(KEEP_DAYS)
        entries = (entries.filter { it.date != entry.date } + entry).filter { !it.date.isBefore(keepFrom) }.sortedBy { it.date }
        save()
    }

    @Synchronized
    fun clear() {
        entries = emptyList()
        save()
    }

    private fun save() {
        val f = file ?: return
        runCatching {
            val array = JSONArray()
            entries.forEach { array.put(JSONObject().put("date", it.date.toString()).put("text", it.text)) }
            val temp = File(f.parentFile, f.name + ".tmp")
            temp.writeText(array.toString())
            temp.renameTo(f) || run { f.writeText(array.toString()); true }
        }.onFailure { EventLog.add("DIARY", "Couldn't save the diary: ${it.message}") }
    }

    private fun parse(json: String): List<DiaryEntry> {
        val array = JSONArray(json)
        return List(array.length()) { i ->
            val o = array.getJSONObject(i)
            DiaryEntry(LocalDate.parse(o.getString("date")), o.getString("text"))
        }
    }
}
