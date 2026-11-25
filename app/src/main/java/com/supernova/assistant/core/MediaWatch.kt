package com.supernova.assistant.core

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationManagerCompat

/**
 * Watches music apps (Spotify, YouTube Music…) through Notification access and logs when they
 * play, pause or change track. This is how the lab spots a quick pause/resume from a button press.
 */
object MediaWatch {
    private val handler = Handler(Looper.getMainLooper())
    private var manager: MediaSessionManager? = null
    private val attached = mutableListOf<Pair<MediaController, MediaController.Callback>>()
    private var lastSummary = ""
    private var ownPackage = ""

    val controllers: List<MediaController> get() = attached.map { it.first }

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        attach(list.orEmpty())
    }

    fun hasAccess(context: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

    fun start(context: Context) {
        if (manager != null || !hasAccess(context)) return
        ownPackage = context.packageName
        val sessionManager = context.getSystemService(MediaSessionManager::class.java)
        val component = ComponentName(context, MediaWatcherService::class.java)
        try {
            sessionManager.addOnActiveSessionsChangedListener(sessionsListener, component, handler)
            manager = sessionManager
            attach(sessionManager.getActiveSessions(component))
        } catch (e: SecurityException) {
            EventLog.add("MUSIC", "Can't see music apps yet: ${e.message}")
        }
    }

    private fun attach(sessions: List<MediaController>) {
        attached.forEach { (controller, callback) -> controller.unregisterCallback(callback) }
        attached.clear()
        // Only other apps' music: SuperNova's own media session must never be "the music app".
        val list = sessions.filter { it.packageName != ownPackage }
        for (controller in list) {
            val app = controller.packageName
            val callback = object : MediaController.Callback() {
                private var lastState: Int? = controller.playbackState?.state
                private var lastTitle: String? = controller.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)

                override fun onPlaybackStateChanged(state: PlaybackState?) {
                    val now = state?.state
                    if (now != lastState) {
                        lastState = now
                        EventLog.add("MUSIC", "$app: ${playbackStateName(now)}")
                    }
                }

                override fun onMetadataChanged(metadata: MediaMetadata?) {
                    val title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
                    if (title != null && title != lastTitle) {
                        lastTitle = title
                        EventLog.add("MUSIC", "$app: new track \"$title\"")
                    }
                }
            }
            controller.registerCallback(callback, handler)
            attached += controller to callback
        }
        val summary = list.joinToString { "${it.packageName} (${playbackStateName(it.playbackState?.state)})" }
            .ifEmpty { "none" }
        if (summary != lastSummary) {
            lastSummary = summary
            EventLog.add("MUSIC", "Music apps: $summary")
        }
    }
}
