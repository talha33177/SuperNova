package com.supernova.assistant.core

import android.app.Notification
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat

/** A message that arrived as a notification from a messaging app. */
data class InMessage(
    val appName: String,
    val sender: String,
    /** The group's name for a group chat, otherwise null. */
    val group: String?,
    val text: String,
    val time: Long,
    /** The notification's own reply button, which Nova uses to reply (as smartwatches do). */
    val reply: Notification.Action?,
) {
    /** "Rahim on WhatsApp", or "Rahim in Family on WhatsApp". */
    val from: String get() = sender + (group?.let { " in $it" } ?: "") + " on $appName"
}

/**
 * New messages from WhatsApp, SMS and other messaging apps, read from their notifications
 * (Notification access, which Nova already has for music). Nothing is stored or sent anywhere:
 * messages stay in memory until they're read, and are forgotten when Nova mode stops.
 */
object MessageInbox {
    private val apps = mapOf(
        "com.whatsapp" to "WhatsApp",
        "com.whatsapp.w4b" to "WhatsApp Business",
        "com.google.android.apps.messaging" to "Messages",
        "com.samsung.android.messaging" to "Messages",
        "com.facebook.orca" to "Messenger",
        "org.telegram.messenger" to "Telegram",
        "com.imo.android.imoim" to "imo",
        "com.viber.voip" to "Viber",
        "org.thoughtcrime.securesms" to "Signal",
    )

    private val unread = ArrayDeque<InMessage>()
    private val lastSeen = mutableMapOf<String, Long>() // per conversation: the newest message time handled

    /** The message Nova last read or announced: replies go to it. */
    @Volatile
    var current: InMessage? = null

    /** Called on the main thread with each new message. */
    @Volatile
    var onNew: ((InMessage) -> Unit)? = null

    /** All unread messages, oldest first, without marking them read. */
    @Synchronized
    fun unread(): List<InMessage> = unread.toList()

    /**
     * Takes up to [max] unread messages that match [pick], oldest first, and marks only those read.
     * The rest stay unread for next time (before, "here are the latest 4" quietly dropped the others).
     */
    @Synchronized
    fun take(max: Int, pick: (InMessage) -> Boolean): List<InMessage> {
        val chosen = unread.filter(pick).take(max)
        chosen.forEach { unread.remove(it) }
        return chosen
    }

    @Synchronized
    fun hasUnread(): Boolean = unread.isNotEmpty()

    @Synchronized
    fun clear() {
        unread.clear()
        current = null
    }

    /** Reads a notification; returns the new messages in it (usually one). */
    fun fromNotification(sbn: StatusBarNotification): List<InMessage> {
        val appName = apps[sbn.packageName] ?: return emptyList()
        val notification = sbn.notification
        if (sbn.isOngoing || notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return emptyList()
        val reply = notification.actions?.firstOrNull { !it.remoteInputs.isNullOrEmpty() }
        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification)
        val found = if (style != null && style.messages.isNotEmpty()) {
            val group = style.conversationTitle?.toString()?.let(::tidyName)?.takeIf { style.isGroupConversation }
            style.messages
                // A message without a sender, or from you, is your own reply.
                .filter { it.person != null && it.person?.name?.toString() != style.user.name?.toString() }
                .map { m ->
                    InMessage(appName, tidyName(m.person?.name?.toString() ?: "Someone"), group, m.text?.toString().orEmpty(), m.timestamp, reply)
                }
        } else {
            // Without the messaging layout, only notifications marked as messages count (not "Chat heads active").
            if (notification.category != Notification.CATEGORY_MESSAGE) return emptyList()
            val extras = notification.extras
            val sender = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: return emptyList()
            val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: return emptyList()
            listOf(InMessage(appName, tidyName(sender), null, text, sbn.postTime, reply))
        }
        val key = sbn.packageName + "/" + sbn.tag + "/" + sbn.id
        synchronized(this) {
            val since = lastSeen[key] ?: (System.currentTimeMillis() - 10 * 60_000) // only recent ones the first time
            val fresh = found.filter {
                it.time > since && it.text.isNotBlank() && !summary.matches(it.text) && recent.add(it.from + "\n" + it.text)
            }
            while (recent.size > 200) recent.remove(recent.first())
            if (found.isNotEmpty()) lastSeen[key] = maxOf(since, found.maxOf { it.time })
            unread.addAll(fresh)
            while (unread.size > 60) unread.removeFirst()
            return fresh
        }
    }

    /** Messages already handled (sender and text), so an updated notification isn't announced twice. */
    private val recent = LinkedHashSet<String>()

    /** "~ Kamrul islam" (WhatsApp's mark for people not in your contacts) → "Kamrul islam"; "Office (25 messages)" → "Office". */
    private fun tidyName(name: String): String =
        name.removePrefix("~").replace(Regex("\\s*\\(\\d+ (?:new )?messages?\\)\\s*$"), "").trim().ifEmpty { "Someone" }

    /** WhatsApp's "3 new messages" and similar lines aren't messages. */
    private val summary = Regex("\\d+ (?:new )?messages?(?: from \\d+ chats)?|Checking for new messages", RegexOption.IGNORE_CASE)

    /** Sends [text] through the message's reply button. False if that app's notification can't take a reply. */
    fun reply(context: Context, message: InMessage, text: String): Boolean {
        val action = message.reply ?: return false
        val inputs = action.remoteInputs ?: return false
        val results = Bundle().apply { inputs.forEach { putCharSequence(it.resultKey, text) } }
        val intent = Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        RemoteInput.addResultsToIntent(inputs, intent, results)
        return runCatching { action.actionIntent.send(context, 0, intent) }
            .onFailure { EventLog.add("MESSAGE", "Reply failed: ${it.message}") }
            .isSuccess
    }
}
