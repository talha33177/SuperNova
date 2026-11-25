package com.supernova.brain.ai

/** One AI service plus your key for it. Any service that accepts OpenAI-style chat requests works. */
data class Provider(
    val name: String,
    val baseUrl: String,
    val model: String,
    val apiKey: String,
    val reasoningEffort: String? = null,
) {
    /** Never shows the key, so it can't end up in logs. */
    override fun toString() = "$name ($model)"
}

/** Ready-made settings for the free services. Models change often, so each one can be overridden. */
object Presets {
    fun groq(key: String, model: String? = null) =
        Provider("Groq", "https://api.groq.com/openai/v1", model ?: "openai/gpt-oss-120b", key, reasoningEffort = "low")

    fun gemini(key: String, model: String? = null) =
        Provider(
            "Gemini", "https://generativelanguage.googleapis.com/v1beta/openai",
            model ?: "gemini-flash-latest", key, reasoningEffort = "low",
        )

    /**
     * Gemini's free models, newest first. Google's free tier often answers "503: overloaded" for
     * the newest model, and retires old ones; with several, the next one answers instead.
     */
    val GEMINI_MODELS = listOf("gemini-flash-latest", "gemini-flash-lite-latest") // the 2.5 models have been retired

    fun geminiModels(key: String): List<Provider> = GEMINI_MODELS.map { gemini(key, it) }

    fun openRouter(key: String, model: String? = null) =
        Provider("OpenRouter", "https://openrouter.ai/api/v1", model ?: "openai/gpt-oss-20b:free", key)
}

/**
 * Your AI services in order of preference. One that hits its free limit or fails is skipped
 * for a while, so the next one answers instead.
 */
class ProviderPool(val providers: List<Provider>, private val now: () -> Long = System::currentTimeMillis) {
    private val blockedUntil = mutableMapOf<Provider, Long>()

    fun usable(): List<Provider> = providers.filter { (blockedUntil[it] ?: 0L) <= now() }

    fun block(provider: Provider, millis: Long) {
        blockedUntil[provider] = now() + millis
    }
}
