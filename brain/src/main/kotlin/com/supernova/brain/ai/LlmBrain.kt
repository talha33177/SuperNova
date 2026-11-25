package com.supernova.brain.ai

import com.supernova.brain.Command
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.io.IOException

data class ChatMessage(val role: String, val content: String)

class NoAiAvailable(message: String) : Exception(message)

/** Asks your AI services in order, skipping any that hit their free limit, until one answers. */
class LlmBrain(
    private val pool: ProviderPool,
    private val transport: HttpTransport = OkHttpTransport(),
    private val timeoutMillis: Long = 5_000, // a slow service is skipped quickly; the next one answers
) {
    /** [speech] is the AI's spoken answer; [commands] are the phone actions it asked for. */
    data class Answer(val speech: String?, val commands: List<Command>, val provider: Provider)

    private var problems: List<String> = emptyList()
    private var answeredBy: Provider? = null

    /** Why services failed during the last question (shown in the chat and, later, the History screen). */
    fun takeProblems(): List<String> = problems.also { problems = emptyList() }

    /** Which service answered the last question, or null if none did (or the AI wasn't asked). */
    fun takeAnsweredBy(): Provider? = answeredBy.also { answeredBy = null }

    suspend fun ask(messages: List<ChatMessage>, systemPrompt: String, allowTools: Boolean = true): Answer {
        val failures = mutableListOf<String>()
        try {
            for (provider in pool.usable()) {
                val response = try {
                    withTimeout(timeoutMillis) { send(provider, messages, systemPrompt, allowTools) }
                } catch (e: TimeoutCancellationException) {
                    failures += "$provider: too slow"
                    pool.block(provider, SHORT_PAUSE)
                    continue
                } catch (e: IOException) {
                    failures += "$provider: network problem (${e.message})"
                    pool.block(provider, SHORT_PAUSE)
                    continue
                }
                when (response.code) {
                    in 200..299 -> {
                        parse(response.body, provider)?.let {
                            answeredBy = provider
                            return it
                        }
                        failures += "$provider: empty or unreadable answer"
                    }
                    429 -> {
                        failures += "$provider: free limit reached"
                        pool.block(provider, retryAfterMillis(response) ?: LIMIT_PAUSE)
                    }
                    401, 403 -> {
                        failures += "$provider: key not accepted"
                        pool.block(provider, LONG_PAUSE)
                    }
                    404 -> {
                        failures += "$provider: model not found"
                        pool.block(provider, LONG_PAUSE)
                    }
                    in 500..599 -> {
                        failures += "$provider: service error ${response.code}"
                        pool.block(provider, SHORT_PAUSE)
                    }
                    else -> failures += "$provider: error ${response.code}: ${response.body.take(300)}"
                }
            }
        } finally {
            problems = failures
        }
        throw NoAiAvailable(if (failures.isEmpty()) "No AI service is available" else failures.joinToString("; "))
    }

    private suspend fun send(provider: Provider, messages: List<ChatMessage>, systemPrompt: String, allowTools: Boolean): HttpResponse {
        val body = buildJsonObject {
            put("model", provider.model)
            putJsonArray("messages") {
                addJsonObject {
                    put("role", "system")
                    put("content", systemPrompt)
                }
                for (message in messages) {
                    addJsonObject {
                        put("role", message.role)
                        put("content", message.content)
                    }
                }
            }
            if (allowTools) {
                put("tools", Tools.definitions)
                put("tool_choice", "auto")
            }
            put("temperature", 0.5)
            put("max_tokens", 1000)
            provider.reasoningEffort?.let { put("reasoning_effort", it) }
        }
        return transport.postJson(
            url = provider.baseUrl.trimEnd('/') + "/chat/completions",
            headers = mapOf("Authorization" to "Bearer ${provider.apiKey}"),
            body = body.toString(),
        )
    }

    private fun parse(body: String, provider: Provider): Answer? {
        val root = runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return null
        val choice = (root["choices"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        val message = choice["message"] as? JsonObject ?: return null
        val speech = (message["content"] as? JsonPrimitive)?.contentOrNull?.let(::forSpeech)
        val commands = (message["tool_calls"] as? JsonArray).orEmpty().mapNotNull { call ->
            val function = (call as? JsonObject)?.get("function") as? JsonObject ?: return@mapNotNull null
            val name = (function["name"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            Tools.toCommand(name, arguments(function["arguments"]))
        }
        if (speech.isNullOrBlank() && commands.isEmpty()) return null
        return Answer(speech, commands, provider)
    }

    /** Tool arguments normally arrive as a JSON string, but some services send an object. */
    private fun arguments(element: JsonElement?): JsonObject = when (element) {
        is JsonObject -> element
        is JsonPrimitive -> element.contentOrNull
            ?.let { runCatching { Json.parseToJsonElement(it).jsonObject }.getOrNull() }
            ?: JsonObject(emptyMap())
        else -> JsonObject(emptyMap())
    }

    /**
     * Spoken answers can't use markdown, so strip it. Some models also tack "Sorry, I can't help
     * with that." onto the end of a real answer; drop that, so Nova doesn't contradict herself.
     */
    private fun forSpeech(text: String): String {
        val plain = text.replace('’', '\'').replace(Regex("[*_#`>]+"), "").replace(Regex("\\s+"), " ").trim()
        val withoutRefusal = plain.replace(trailingRefusal, "").trim()
        return if (withoutRefusal.length >= 20) withoutRefusal else plain
    }

    private val trailingRefusal =
        Regex("\\s*(?:I'm )?sorry,? (?:but )?I can(?:'t|not) (?:help|assist) with that\\.?$", RegexOption.IGNORE_CASE)

    private fun retryAfterMillis(response: HttpResponse): Long? =
        response.headers["retry-after"]?.trim()?.toDoubleOrNull()?.let { (it * 1000).toLong().coerceIn(5_000, 3_600_000) }

    private companion object {
        const val SHORT_PAUSE = 30_000L
        const val LIMIT_PAUSE = 60_000L
        const val LONG_PAUSE = 6 * 3_600_000L
    }
}
