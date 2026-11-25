package com.supernova.brain

/**
 * The polite "I'm riding" reply Nova sends for you: "Hello! I'm SuperNova, Talha's AI assistant…".
 * The words can be changed in Settings; {name} stands for your name (from what Nova remembers).
 */
object BusyMessage {
    const val DEFAULT_TEMPLATE =
        "Hello! I'm SuperNova, {name}'s AI assistant. {name} is riding right now and can't read messages, " +
            "but will text you back as soon as possible."

    /** Used when Nova doesn't know your name yet, so the message never says "{name}". */
    private const val NO_NAME =
        "Hello! I'm SuperNova, an AI assistant. The person you messaged is riding right now and can't read " +
            "messages, but will text you back as soon as possible."

    /**
     * The message to send. [template] is yours from Settings (or the default), [name] is your name if
     * Nova knows it, and [note] is anything you added ("I'll call after 6").
     */
    fun text(template: String?, name: String?, note: String? = null): String {
        val words = template?.takeIf { it.isNotBlank() } ?: DEFAULT_TEMPLATE
        val base = when {
            "{name}" !in words -> words
            name != null -> words.replace("{name}", name)
            words == DEFAULT_TEMPLATE -> NO_NAME
            else -> words.replace("{name}'s ", "").replace("{name}", "the person you messaged")
        }.trim()
        val extra = note?.trim()?.trimEnd('.', '!')?.takeIf { it.isNotEmpty() } ?: return base
        val said = extra.replaceFirstChar(Char::uppercaseChar)
        return "$base ${name ?: "They"} ${if (name != null) "says" else "say"}: $said."
    }
}
