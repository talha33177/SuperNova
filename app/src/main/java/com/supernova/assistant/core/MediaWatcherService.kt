package com.supernova.assistant.core

import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Turning on Notification access for this service lets the app see and control music apps, and
 * hear about new messages from WhatsApp, SMS and other messaging apps.
 */
class MediaWatcherService : NotificationListenerService() {
    private val main = Handler(Looper.getMainLooper())

    override fun onListenerConnected() {
        instance = this
        EventLog.add("ACCESS", "Notification access is on")
        MediaWatch.start(applicationContext)
    }

    override fun onListenerDisconnected() {
        if (instance === this) instance = null
    }

    companion object {
        @Volatile
        private var instance: MediaWatcherService? = null

        private const val MAPS = "com.google.android.apps.maps"

        /**
         * Stops Google Maps navigation by pressing the "Exit navigation" button on its notification
         * (Maps offers no other way for apps to stop it). Null if it worked, otherwise why not.
         */
        fun stopNavigation(): String? {
            val service = instance ?: return "I need notification access to stop the navigation."
            val maps = runCatching { service.activeNotifications.orEmpty() }.getOrDefault(emptyArray())
                .filter { it.packageName == MAPS }
            if (maps.isEmpty()) return "Google Maps isn't navigating right now."
            val exit = maps.flatMap { it.notification.actions.orEmpty().toList() }
                .firstOrNull { action -> Regex("(?i)exit|stop|end|close").containsMatchIn(action.title?.toString().orEmpty()) }
                // Maps' navigation notification has a single button, "Exit navigation" (its label depends on the language).
                ?: maps.firstOrNull { it.notification.category == android.app.Notification.CATEGORY_NAVIGATION }
                    ?.notification?.actions?.singleOrNull()
                ?: return "I couldn't find Maps' exit button. The navigation notification may be hidden."
            return runCatching { exit.actionIntent.send(); null }
                .getOrElse { "Maps didn't let me stop it: ${it.message}" }
                .also { EventLog.add("MAPS", if (it == null) "Pressed \"${exit.title}\" in Google Maps" else "Couldn't stop navigation: $it") }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val fresh = runCatching { MessageInbox.fromNotification(sbn) }
            .onFailure { EventLog.add("MESSAGE", "Couldn't read a ${sbn.packageName} notification: ${it.message}") }
            .getOrNull().orEmpty()
        for (message in fresh) {
            EventLog.add("MESSAGE", "New message from ${message.from}")
            main.post { MessageInbox.onNew?.invoke(message) }
        }
        // Calls: who's ringing on WhatsApp or Messenger, missed app calls, and the phone app's own call screen.
        runCatching { CallWatch.fromNotification(sbn) }
            .onFailure { EventLog.add("CALL", "Couldn't read a ${sbn.packageName} call notification: ${it.message}") }
            .getOrNull()?.let { event -> main.post { CallWatch.onEvent?.invoke(event) } }
    }

    // A ringing app call's notification goes when the call is answered elsewhere or the caller gives up.
    override fun onNotificationRemoved(sbn: StatusBarNotification) = CallWatch.removed(sbn.key)
}
