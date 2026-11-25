package com.supernova.assistant.core

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.location.LocationRequest
import android.os.CancellationSignal
import android.os.SystemClock
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** Roughly where the phone is: close enough for the weather. Needs the approximate location permission. */
object PhoneLocation {
    private const val FRESH_MS = 2 * 60 * 60_000L // a location from the last 2 hours is fine for the weather
    private const val TOO_OLD_MS = 3 * 24 * 60 * 60_000L
    private val providers = listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)

    fun hasPermission(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** False when the phone's Location switch is off. */
    fun isTurnedOn(context: Context): Boolean = context.getSystemService(LocationManager::class.java).isLocationEnabled

    /**
     * The phone's last known location if it's recent, otherwise a new one (waiting up to [waitMs]),
     * otherwise an older one from the last few days. Null if there's none or no permission.
     */
    suspend fun find(context: Context, waitMs: Long = 6_000, precise: Boolean = false): Location? {
        if (!hasPermission(context)) return null
        val manager = context.getSystemService(LocationManager::class.java)
        val known = lastKnown(manager)
        // Sharing where you are needs a fresh, accurate fix; the weather is happy with an older one.
        val goodEnough = if (precise) known != null && ageMs(known) < 60_000 && known.accuracy < 50 else known != null && ageMs(known) < FRESH_MS
        if (goodEnough) return known
        val current = withTimeoutOrNull(waitMs) { current(context, manager, waitMs, precise) }
        return current ?: known?.takeIf { ageMs(it) < TOO_OLD_MS }
    }

    fun hasPrecisePermission(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** How old [location] is, in minutes. */
    fun ageMinutes(location: Location): Long = ageMs(location) / 60_000

    private fun ageMs(location: Location): Long =
        (SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos) / 1_000_000

    @SuppressLint("MissingPermission") // find() checks the permission first
    private fun lastKnown(manager: LocationManager): Location? =
        providers.mapNotNull { provider -> runCatching { manager.getLastKnownLocation(provider) }.getOrNull() }
            .maxByOrNull { it.elapsedRealtimeNanos }

    @SuppressLint("MissingPermission") // find() checks the permission first
    private suspend fun current(context: Context, manager: LocationManager, waitMs: Long, precise: Boolean): Location? {
        val provider = providers.firstOrNull { manager.hasProvider(it) && manager.isProviderEnabled(it) } ?: return null
        val request = LocationRequest.Builder(1_000L)
            .setQuality(if (precise) LocationRequest.QUALITY_HIGH_ACCURACY else LocationRequest.QUALITY_BALANCED_POWER_ACCURACY)
            .setDurationMillis(waitMs)
            .build()
        return suspendCancellableCoroutine<Location?> { cont ->
            val cancel = CancellationSignal()
            cont.invokeOnCancellation { cancel.cancel() }
            try {
                manager.getCurrentLocation(provider, request, cancel, context.mainExecutor) { location ->
                    if (cont.isActive) cont.resume(location)
                }
            } catch (e: RuntimeException) {
                EventLog.add("WEATHER", "Couldn't ask for the location: ${e.message}")
                if (cont.isActive) cont.resume(null)
            }
        }
    }
}
