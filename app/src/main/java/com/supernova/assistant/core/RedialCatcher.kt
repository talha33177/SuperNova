package com.supernova.assistant.core

import android.app.KeyguardManager
import android.net.Uri
import android.os.SystemClock
import android.telecom.CallRedirectionService
import android.telecom.PhoneAccountHandle

/**
 * Lab test: turns a headset's "redial" (2, 3 or 4 presses on many headsets, including the helmet)
 * into a Nova button. Once SuperNova is allowed as the call redirection app, Android shows it every
 * outgoing call before dialling. During Nova mode, a call SuperNova didn't place itself, made while
 * the phone is locked or while SuperNova is on screen, is cancelled before it dials, and Nova
 * speaks instead. Any other call goes through untouched. Emergency calls never come here.
 */
class RedialCatcherService : CallRedirectionService() {
    override fun onPlaceCall(handle: Uri, initialPhoneAccount: PhoneAccountHandle, allowInteractiveResponse: Boolean) {
        val locked = getSystemService(KeyguardManager::class.java).isKeyguardLocked
        val catchIt = NovaService.running.value && !RedialCatcher.isOwnCall() && (locked || RedialCatcher.appOnScreen)
        if (catchIt) {
            cancelCall()
            EventLog.add("ASSISTANT", "Headset redial caught and cancelled before dialling. Nova wakes up instead.")
            NovaService.wake()
        } else {
            placeCallUnmodified()
        }
    }
}

/** Shared state for the redial catcher. */
object RedialCatcher {
    /** True while SuperNova's screen is open, so redials during desk tests are caught too. */
    @Volatile
    var appOnScreen = false

    @Volatile
    private var ownCallAt = 0L

    /** Call this just before SuperNova places a call itself, so that call isn't caught. */
    fun markOwnCall() {
        ownCallAt = SystemClock.elapsedRealtime()
    }

    fun isOwnCall(): Boolean = SystemClock.elapsedRealtime() - ownCallAt < 15_000
}
