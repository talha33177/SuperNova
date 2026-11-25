package com.supernova.assistant.core

import android.content.Context
import com.supernova.brain.Memory
import org.json.JSONArray

/** Nova's memory of you, kept only on this phone (not backed up, not uploaded). */
class PhoneMemory(context: Context) : Memory {
    private val prefs = context.applicationContext.getSharedPreferences("memory", Context.MODE_PRIVATE)

    override fun facts(): List<String> = runCatching {
        val array = JSONArray(prefs.getString("facts", "[]"))
        List(array.length()) { array.getString(it) }
    }.getOrDefault(emptyList())

    override fun save(facts: List<String>) {
        prefs.edit().putString("facts", JSONArray(facts).toString()).apply()
    }

    fun forget(fact: String) = save(facts() - fact)

    fun forgetAll() = save(emptyList())
}
