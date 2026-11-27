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

    /** The default for someone whose call you missed. */
    private const val CALL_TEMPLATE =
        "Hello! I'm SuperNova, {name}'s AI assistant. {name} is riding right now and can't take calls, " +
            "but will call you back as soon as possible."

    private const val CALL_NO_NAME =
        "Hello! I'm SuperNova, an AI assistant. The person you called is riding right now and can't take " +
            "calls, but will call you back as soon as possible."

    /**
     * The message to send. [template] is yours from Settings (or the default), [name] is your name if
     * Nova knows it, and [note] is anything you added ("I'll call after 6").
     */
    fun text(template: String?, name: String?, note: String? = null): String =
        build(template?.takeIf { it.isNotBlank() } ?: DEFAULT_TEMPLATE, DEFAULT_TEMPLATE, NO_NAME, "the person you messaged", name, note)

    /**
     * The busy message for someone whose call you missed: your own words if you changed them in
     * Settings, otherwise the default, worded for a call ("can't take calls, but will call you back").
     */
    fun forCall(template: String?, name: String?, note: String? = null): String {
        val custom = template?.takeIf { it.isNotBlank() && it.trim() != DEFAULT_TEMPLATE }
        return if (custom != null) text(custom, name, note) else build(CALL_TEMPLATE, CALL_TEMPLATE, CALL_NO_NAME, "the person you called", name, note)
    }

    private fun build(words: String, default: String, noName: String, them: String, name: String?, note: String?): String {
        val base = when {
            "{name}" !in words -> words
            name != null -> words.replace("{name}", name)
            words == default -> noName
            else -> words.replace("{name}'s ", "").replace("{name}", them)
        }.trim()
        val extra = note?.trim()?.trimEnd('.', '!')?.takeIf { it.isNotEmpty() } ?: return base
        val said = extra.replaceFirstChar(Char::uppercaseChar)
        return "$base ${name ?: "They"} ${if (name != null) "says" else "say"}: $said."
    }
}
