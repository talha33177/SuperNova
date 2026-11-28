package com.supernova.assistant.core

import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.supernova.assistant.ui.NovaMark
import com.supernova.assistant.ui.NovaState

/**
 * Nova's supernova on top of whatever app is open, at the bottom middle of the screen, while you talk to
 * her with the phone unlocked: like Siri's orb. It grows in when a conversation starts, moves with the
 * voice (yours and hers), and shrinks away when it ends; tapping it ends the conversation. Needs Android's
 * "Appear on top" permission. Call from the main thread.
 */
class NovaOverlay(private val context: Context, private val onTap: () -> Unit) {
    private val windows = context.getSystemService(WindowManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val shown = mutableStateOf(false)
    private var view: ComposeView? = null
    private var owner: WindowOwner? = null
    private val removeView = Runnable { remove() }

    /** Whether Android lets Nova appear on top of other apps (the user allows it once in Settings). */
    fun allowed(): Boolean = Settings.canDrawOverlays(context)

    /** Grows the supernova in. False if Android won't allow it. */
    fun show(): Boolean {
        handler.removeCallbacks(removeView)
        if (view == null) {
            if (!allowed()) return false
            val owner = WindowOwner()
            val compose = ComposeView(context).apply {
                setViewTreeLifecycleOwner(owner)
                setViewTreeSavedStateRegistryOwner(owner)
                setContent { FloatingMark(shown.value, onTap) }
            }
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                // Never takes the keyboard or touches outside it; drawn on the GPU, which the live picture needs.
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                y = (28 * context.resources.displayMetrics.density).toInt() // above the gesture bar
                title = "Nova"
            }
            try {
                windows.addView(compose, params)
            } catch (e: Exception) {
                EventLog.add("NOVA", "Couldn't show Nova on the screen: ${e.message}")
                owner.destroy()
                return false
            }
            owner.resume()
            this.owner = owner
            view = compose
        }
        shown.value = true
        return true
    }

    /** Shrinks the supernova away, then takes its window off the screen. */
    fun hide() {
        if (view == null) return
        shown.value = false
        handler.removeCallbacks(removeView)
        handler.postDelayed(removeView, 450)
    }

    private fun remove() {
        view?.let { runCatching { windows.removeView(it) } }
        view = null
        owner?.destroy()
        owner = null
    }

    /** What a window needs to host Compose outside an activity: a lifecycle and a place for saved state. */
    private class WindowOwner : SavedStateRegistryOwner {
        private val registry = LifecycleRegistry(this)
        private val saved = SavedStateRegistryController.create(this).apply { performRestore(null) }
        override val lifecycle: Lifecycle get() = registry
        override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry

        fun resume() {
            registry.currentState = Lifecycle.State.RESUMED
        }

        fun destroy() {
            registry.currentState = Lifecycle.State.DESTROYED
        }
    }
}

/**
 * The supernova floating over other apps. It grows up from the bottom edge with a little bounce and
 * shrinks back down. Its own edge fades out, so it needs no shadow to sit on any screen.
 */
@Composable
private fun FloatingMark(shown: Boolean, onTap: () -> Unit) {
    val scale = remember { Animatable(0f) }
    LaunchedEffect(shown) {
        scale.animateTo(
            if (shown) 1f else 0f,
            if (shown) spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMediumLow) else spring(stiffness = Spring.StiffnessMedium),
        )
    }
    Box(
        Modifier
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
                transformOrigin = TransformOrigin(0.5f, 1f)
            }
            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onTap),
    ) {
        NovaMark(NovaState.LISTENING, 88.dp)
    }
}
