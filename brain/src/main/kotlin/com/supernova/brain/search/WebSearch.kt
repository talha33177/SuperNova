package com.supernova.brain.search

import com.supernova.brain.ai.HttpTransport
import com.supernova.brain.ai.OkHttpTransport
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.OkHttpClient
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Looks things up on the web for anything Nova doesn't know: news, scores, prices, opening hours, people.
 * It uses Groq's browser search (run by Exa), which costs nothing extra on Groq's free key: Groq's gpt-oss
 * model searches, reads the pages and answers in a few sentences Nova can say out loud. Google's own search
 * ("grounding") isn't on Gemini's free keys (28 Nov 2026: "Not available" for every Flash model).
 */
class WebSearch(private val http: HttpTransport = OkHttpTransport(searchClient)) {

    sealed interface Result {
        /** What the web says, ready to be read aloud. */
        data class Found(val answer: String) : Result

        /** [say] is for the user, [forLog] what went wrong. */
        data class Failed(val say: String, val forLog: String) : Result
    }

    /** Searches for [query] with the user's Groq [key]; [country] is where the user is, for local answers. */
    suspend fun answer(query: String, key: String?, today: LocalDate, country: String? = null): Result {
        if (key.isNullOrBlank()) return Result.Failed(NO_KEY, "no Groq key")
        val body = buildJsonObject {
            put("model", MODEL)
            putJsonArray("messages") {
                addJsonObject {
                    put("role", "system")
                    put("content", instructions(today, country))
                }
                addJsonObject {
                    put("role", "user")
                    put("content", query)
                }
            }
            putJsonArray("tools") { addJsonObject { put("type", "browser_search") } }
            put("tool_choice", "required")
            put("reasoning_effort", "low") // Groq's advice for browser search: quicker, and far fewer tokens
            put("max_completion_tokens", 2048)
        }.toString()
        val response = try {
            http.postJson(URL, mapOf("Authorization" to "Bearer $key"), body)
        } catch (e: Exception) {
            return Result.Failed("I couldn't reach the search. Check your internet connection.", e.message ?: e.javaClass.simpleName)
        }
        return when (response.code) {
            in 200..299 -> parse(response.body)
            401, 403 -> Result.Failed("Your Groq key didn't work for the search. Check it in Settings, AI services.", "HTTP ${response.code}")
            429 -> Result.Failed(
                "The search is busy right now. Try again in a minute.",
                "HTTP 429 (retry after ${response.headers["retry-after"] ?: "?"} s): ${response.body.take(200)}",
            )
            else -> Result.Failed("The search didn't work this time. Try again in a moment.", "HTTP ${response.code}: ${response.body.take(300)}")
        }
    }

    /** The answer in Groq's reply, cleaned up for speech. */
    internal fun parse(body: String): Result {
        val text = runCatching {
            val message = Json.parseToJsonElement(body).jsonObject["choices"]?.jsonArray?.firstOrNull()?.jsonObject?.get("message") as? JsonObject
            (message?.get("content") as? JsonPrimitive)?.contentOrNull
        }.getOrNull()
        val answer = text?.let(::forSpeech)?.takeIf { it.isNotBlank() }
            ?: return Result.Failed("I couldn't find an answer to that online.", "no answer in the reply: ${body.take(200)}")
        return Result.Found(answer)
    }

    companion object {
        const val MODEL = "openai/gpt-oss-120b"
        private const val URL = "https://api.groq.com/openai/v1/chat/completions"
        private const val MAX_CHARS = 600

        const val NO_KEY = "To search the web I need a free Groq key. You can add one in Settings, under AI services."

        // Searching and reading pages takes longer than a normal answer.
        private val searchClient: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(35, TimeUnit.SECONDS)
            .callTimeout(40, TimeUnit.SECONDS)
            .build()

        internal fun instructions(today: LocalDate, country: String?): String {
            val date = today.format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.ENGLISH))
            val where = country?.let { " The user is in $it, unless the question names another place." } ?: ""
            return "You look things up on the web for Nova, a voice assistant. Today is $date.$where " +
                "Search the web, then answer the question in at most three short sentences that will be read aloud: " +
                "the facts that answer it, with names, numbers and dates. No links, no citations, no lists, no markdown. " +
                "If the web has no clear answer, say so in one sentence."
        }

        /** Citation marks like 【3†L4-L9】, links, markdown and list marks mean nothing read aloud; very long answers are cut at a sentence. */
        fun forSpeech(text: String): String {
            val plain = text
                .replace(Regex("【[^】]*】"), "")
                .replace(Regex("\\[([^\\]]+)]\\([^)]*\\)"), "$1")
                .replace(Regex("https?://[^\\s)\\]]+"), "")
                .replace(Regex("\\(\\s*\\)"), "")
                .replace(Regex("(?m)^\\s*(?:[-•*]|\\d+[.)])\\s+"), "")
                .replace(Regex("[*_#`>|]+"), "")
                .replace(Regex("\\s+"), " ")
                .replace(Regex("\\s+([.,!?;:])"), "$1")
                .trim()
            if (plain.length <= MAX_CHARS) return plain
            val cut = plain.take(MAX_CHARS)
            val end = cut.lastIndexOfAny(charArrayOf('.', '!', '?'))
            return if (end > MAX_CHARS / 3) cut.take(end + 1) else cut.substringBeforeLast(' ') + "…"
        }
    }
}
