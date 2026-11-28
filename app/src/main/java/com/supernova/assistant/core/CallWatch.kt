package com.supernova.assistant.core

import android.Manifest
import android.app.Notification
import android.app.Person
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CallLog
import android.provider.ContactsContract
import android.service.notification.StatusBarNotification
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import androidx.core.os.BundleCompat
import com.supernova.brain.Caller
import com.supernova.brain.MissedCall
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** What a call notification told Nova. */
sealed interface CallEvent {
    /** An app call ringing now (WhatsApp, Messenger…). */
    data class Ringing(val caller: Caller, val app: String) : CallEvent

    /** An app call you didn't take. */
    data class Missed(val call: MissedCall) : CallEvent

    /** The phone app's own incoming-call notification: who's calling, if Android didn't give Nova the number. */
    data class PhoneRinging(val name: String) : CallEvent
}

/**
 * Calls: who's calling, missed calls and calling back. Phone calls come from Android (the ringing
 * number, with the Call log permission) and the call log. App calls (WhatsApp, Messenger…) come from
 * their notifications, which Nova can already see. Every call notification is logged, because each app
 * words them differently and this was written before seeing them on the phone.
 */
object CallWatch {
    private val apps = mapOf(
        "com.whatsapp" to "WhatsApp",
        "com.whatsapp.w4b" to "WhatsApp Business",
        "com.facebook.orca" to "Messenger",
        "org.telegram.messenger" to "Telegram",
        "com.imo.android.imoim" to "imo",
        "com.viber.voip" to "Viber",
        "org.thoughtcrime.securesms" to "Signal",
    )

    /** The number ringing now (or last), from Android's phone-state broadcast, and when it came (epoch ms). */
    @Volatile
    private var ringingNumber: String? = null

    @Volatile
    private var ringingNumberAt = 0L

    /**
     * The ringing number if it came in since [sinceMs] (epoch ms), else null. It can come a moment before
     * Android says the phone is ringing, and an old one must never be taken for the next call.
     */
    fun numberSince(sinceMs: Long): String? = ringingNumber.takeIf { ringingNumberAt >= sinceMs }

    /** Called on the main thread when the ringing number arrives. */
    @Volatile
    var onRingingNumber: ((String) -> Unit)? = null

    /** Called on the main thread with what call notifications say. */
    @Volatile
    var onEvent: ((CallEvent) -> Unit)? = null

    private val appMissed = ArrayDeque<MissedCall>()
    private val lastLogged = mutableMapOf<String, Pair<String, Long>>() // notification key → what was logged, and when
    private val handledAt = mutableMapOf<String, Long>() // "key|kind" → when it was handled, so updates aren't announced twice

    private val missedWords = Regex("(?i)\\bmissed (?:voice |video |audio )?calls?\\b")
    private val answerButton = Regex("(?i)\\b(?:answer|accept|pick up)\\b")
    private val declineButton = Regex("(?i)\\b(?:decline|reject|dismiss|hang up|end call)\\b")

    /** The Answer and Decline buttons of the app call ringing now (WhatsApp, Messenger…), and when it was seen. */
    private class RingingAppCall(val key: String, val answer: Notification.Action?, val decline: Notification.Action?, val seenAt: Long)

    @Volatile
    private var ringingAppCall: RingingAppCall? = null

    /** A notification went: if it was the ringing app call's, its buttons can't be pressed any more. */
    fun removed(key: String) {
        if (ringingAppCall?.key == key) ringingAppCall = null
    }

    /** An app call has been ringing within the last minute and its buttons haven't been used. */
    fun appCallRinging(): Boolean = ringingAppCall?.let { System.currentTimeMillis() - it.seenAt < 60_000 && it.answer != null } == true

    /** Presses the ringing app call's Answer button ([answer]) or its Decline button. False if there's none. */
    fun pressAppCallButton(answer: Boolean): Boolean {
        val call = ringingAppCall?.takeIf { System.currentTimeMillis() - it.seenAt < 60_000 } ?: return false
        val button = (if (answer) call.answer else call.decline) ?: return false
        ringingAppCall = null
        return runCatching {
            button.actionIntent.send()
            true
        }.getOrElse {
            EventLog.add("CALL", "Couldn't press \"${button.title}\": ${it.message}")
            false
        }
    }

    fun hasCallLog(context: Context) =
        context.checkSelfPermission(Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED

    /** Listens for the ringing number while Nova mode is on. Returns how to stop. */
    fun listen(context: Context): () -> Unit {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                if (intent.getStringExtra(TelephonyManager.EXTRA_STATE) != TelephonyManager.EXTRA_STATE_RINGING) return
                // Deprecated, but still how an app that isn't the phone app learns the number (with the Call log permission).
                @Suppress("DEPRECATION")
                val number = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER)?.takeIf { it.any(Char::isDigit) } ?: return
                ringingNumber = number
                ringingNumberAt = System.currentTimeMillis()
                onRingingNumber?.invoke(number)
            }
        }
        // A protected broadcast that only Android itself sends, so no other app can fake it.
        ContextCompat.registerReceiver(context, receiver, IntentFilter(TelephonyManager.ACTION_PHONE_STATE_CHANGED), ContextCompat.RECEIVER_EXPORTED)
        return { runCatching { context.unregisterReceiver(receiver) } }
    }

    /** The contact's name for [number], or null if it isn't saved. */
    fun nameFor(context: Context, number: String): String? = runCatching {
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        context.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotBlank() } else null
        }
    }.getOrNull()

    /**
     * Calls you didn't take since [sinceMs] (epoch ms), newest first: phone calls from the call log
     * (missed or declined) and app calls seen in notifications.
     */
    fun missedSince(context: Context, sinceMs: Long, limit: Int = 20): List<MissedCall> {
        val phone = if (!hasCallLog(context)) emptyList() else runCatching {
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME, CallLog.Calls.DATE, CallLog.Calls.NUMBER_PRESENTATION),
                "${CallLog.Calls.DATE} >= ? AND ${CallLog.Calls.TYPE} IN (${CallLog.Calls.MISSED_TYPE}, ${CallLog.Calls.REJECTED_TYPE})",
                arrayOf(sinceMs.toString()),
                "${CallLog.Calls.DATE} DESC",
            )?.use { c ->
                buildList {
                    while (size < limit && c.moveToNext()) {
                        val shown = c.getInt(3) == CallLog.Calls.PRESENTATION_ALLOWED
                        val number = c.getString(0)?.takeIf { shown && it.any(Char::isDigit) }
                        val name = c.getString(1)?.takeIf { it.isNotBlank() } ?: number?.let { nameFor(context, it) }
                        add(MissedCall(Caller(name, number), localTime(c.getLong(2))))
                    }
                }
            }.orEmpty()
        }.onFailure { EventLog.add("CALL", "Couldn't read the call log: ${it.message}") }.getOrDefault(emptyList())
        val since = localTime(sinceMs)
        val fromApps = synchronized(appMissed) { appMissed.filter { !it.at.isBefore(since) } }
        return (phone + fromApps).sortedByDescending { it.at }.take(limit)
    }

    /** The SIM your call history points to, and why (for the log). */
    data class SimGuess(val sim: Int, val why: String)

    /**
     * The SIM (1 or 2) your call history points to for [number]: the one last used with that number, else
     * the one used for at least 70 % of your calls in the last 60 days (5 or more). [slotOf] maps the call
     * log's phone account to a SIM. Null when there's no clear answer, and then Nova asks.
     */
    fun usualSim(context: Context, number: String?, slotOf: Map<String, Int>): SimGuess? {
        if (!hasCallLog(context) || slotOf.isEmpty()) return null
        val wanted = number?.let(::lastDigits)?.takeIf { it.length >= 7 }
        val since = System.currentTimeMillis() - 60L * 24 * 60 * 60_000
        var forNumber: Int? = null
        val outgoing = IntArray(3)
        val unknown = mutableSetOf<String>()
        runCatching {
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.PHONE_ACCOUNT_ID, CallLog.Calls.TYPE),
                "${CallLog.Calls.DATE} >= ?",
                arrayOf(since.toString()),
                "${CallLog.Calls.DATE} DESC",
            )?.use { c ->
                var seen = 0
                while (seen++ < 400 && c.moveToNext()) {
                    val account = c.getString(1) ?: continue
                    val slot = slotOf[account]
                    if (slot == null) {
                        unknown += account
                        continue
                    }
                    if (forNumber == null && wanted != null && lastDigits(c.getString(0).orEmpty()) == wanted) forNumber = slot
                    if (c.getInt(2) == CallLog.Calls.OUTGOING_TYPE) outgoing[slot]++
                }
            }
        }.onFailure { EventLog.add("CALL", "Couldn't read the call log for the SIM: ${it.message}") }
        if (unknown.isNotEmpty() && unknownAccountsLogged.add(unknown.sorted().joinToString())) {
            EventLog.add("CALL", "Call log accounts that aren't a known SIM: ${unknown.joinToString()} (SIMs: ${slotOf.entries.joinToString { "${it.key}=${it.value}" }})")
        }
        forNumber?.let { return SimGuess(it, "the SIM you last used with this number") }
        val total = outgoing[1] + outgoing[2]
        val top = if (outgoing[1] >= outgoing[2]) 1 else 2
        return if (total >= 5 && outgoing[top] * 10 >= total * 7) SimGuess(top, "${outgoing[top]} of your last $total calls") else null
    }

    private val unknownAccountsLogged = mutableSetOf<String>()

    private fun lastDigits(number: String) = number.filter(Char::isDigit).takeLast(10)

    /** The newest call-log entry, for the log: what Android recorded for the call that just ended. */
    fun describeNewest(context: Context): String {
        if (!hasCallLog(context)) return "no call log permission"
        return runCatching {
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI, arrayOf(CallLog.Calls.TYPE, CallLog.Calls.DATE), null, null, "${CallLog.Calls.DATE} DESC",
            )?.use { c ->
                if (!c.moveToFirst()) return@use "the call log is empty"
                "newest call log entry: type ${c.getInt(0)}, ${(System.currentTimeMillis() - c.getLong(1)) / 1000} s ago"
            } ?: "no call log"
        }.getOrElse { "couldn't read the call log: ${it.message}" }
    }

    /** Reads a call notification from any app (logged), and returns what it means. */
    fun fromNotification(sbn: StatusBarNotification): CallEvent? {
        val n = sbn.notification
        val extras = n.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        // A chat message saying "I gave you a missed call" (common here) is a message, not a missed call.
        val chat = n.category == Notification.CATEGORY_MESSAGE || extras.containsKey(Notification.EXTRA_MESSAGES)
        val missed = n.category == Notification.CATEGORY_MISSED_CALL || (!chat && missedWords.containsMatchIn("$title $text"))
        if (n.category != Notification.CATEGORY_CALL && !missed) return null

        val callType = extras.getInt("android.callType", 0) // Android's call layout: 1 incoming, 2 ongoing, 3 screening
        val person = BundleCompat.getParcelable(extras, "android.callPerson", Person::class.java)?.name?.toString()?.trim()
        val buttons = n.actions.orEmpty().mapNotNull { it.title?.toString() }
        val app = apps[sbn.packageName]
        val incoming = !missed && (callType == 1 || buttons.any { answerButton.containsMatchIn(it) })
        val kind = when {
            missed -> "missed call"
            incoming -> "incoming call"
            else -> "other (ongoing call?)"
        }
        val summary = "${sbn.packageName}: category ${n.category}, call type $callType, title \"$title\", text \"$text\", " +
            "person ${person?.let { "\"$it\"" } ?: "none"}, buttons $buttons → $kind"
        synchronized(lastLogged) {
            // Each change once, but an ongoing call whose text keeps changing (a timer) at most every 10 s.
            val before = lastLogged[sbn.key]
            val now = System.currentTimeMillis()
            if (before?.first != summary && (before == null || !before.first.endsWith(kind) || now - before.second > 10_000)) {
                lastLogged[sbn.key] = summary to now
                while (lastLogged.size > 50) lastLogged.remove(lastLogged.keys.first())
                EventLog.add("CALL", "Notification from $summary")
            }
        }
        // Answered, or turned into a missed call: its ringing buttons are gone.
        if (!incoming && ringingAppCall?.key == sbn.key) ringingAppCall = null
        if (!missed && !incoming) return null
        // Kept fresh on every update while it rings, so "yes" or "no" can press the right button.
        if (incoming && app != null) {
            val actions = n.actions.orEmpty()
            ringingAppCall = RingingAppCall(
                sbn.key,
                answer = actions.firstOrNull { answerButton.containsMatchIn(it.title?.toString().orEmpty()) },
                decline = actions.firstOrNull { declineButton.containsMatchIn(it.title?.toString().orEmpty()) },
                seenAt = System.currentTimeMillis(),
            )
        }
        if (!firstTime("${sbn.key}|${if (missed) "missed:$text" else "incoming"}")) return null

        val name = callerName(title, text, person, app)
        return when {
            missed && app != null -> name?.let { who ->
                MissedCall(Caller(who, null), LocalDateTime.now(), app).also { call ->
                    synchronized(appMissed) {
                        appMissed.addFirst(call)
                        while (appMissed.size > 30) appMissed.removeLast()
                    }
                }.let { CallEvent.Missed(it) }
            }
            missed -> null // a phone call: the call log has it, with the number
            app != null -> name?.let { CallEvent.Ringing(Caller(it, null), app) }
            else -> name?.let { CallEvent.PhoneRinging(it) }
        }
    }

    /** True the first time [what] is seen within a minute: calls ring with notifications that keep updating. */
    private fun firstTime(what: String): Boolean = synchronized(handledAt) {
        val now = System.currentTimeMillis()
        handledAt.entries.removeAll { now - it.value > 60_000 }
        if (what in handledAt) return false
        handledAt[what] = now
        true
    }

    /**
     * The caller's name from a call notification: "Missed voice call from Ammu" → Ammu, else the
     * person or the title, but not a title that only says what it is ("WhatsApp", "Incoming call").
     */
    private fun callerName(title: String, text: String, person: String?, app: String?): String? {
        Regex("(?i)\\bcalls? from (.+)$").find(text)?.groupValues?.get(1)?.trim()?.trimEnd('.')?.takeIf { it.isNotEmpty() }?.let { return it }
        person?.takeIf { it.isNotEmpty() }?.let { return it }
        val generic = title.isEmpty() || title.equals(app, ignoreCase = true) || Regex("(?i)\\bcall|calling\\b").containsMatchIn(title)
        return title.takeUnless { generic }
    }

    private fun localTime(epochMs: Long): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMs), ZoneId.systemDefault())
}
