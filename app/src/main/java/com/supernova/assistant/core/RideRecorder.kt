package com.supernova.assistant.core

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import com.supernova.brain.ride.RideCsv
import com.supernova.brain.ride.RideSecond
import com.supernova.brain.ride.RideSummary
import com.supernova.brain.ride.RideTotals
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/**
 * Records how the phone moves while you ride, as the raw material for a crash detector built later on real
 * rides: one line a second (biggest and average pull, the sharpest change, the fastest turn, and your speed
 * when the phone knows it) in files/ride-YYYYMMDD.csv, kept a week. It never keeps where you are, and it
 * never alerts anyone. tools/ride/README.md says how to read the files.
 *
 * [start] and [stop] are called on the main thread; each recording has its own thread for the readings.
 */
class RideRecorder(private val context: Context) {
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val locations = context.getSystemService(LocationManager::class.java)
    private var session: Session? = null

    val recording: Boolean get() = session != null

    fun start() {
        if (session != null) return
        val accelerometer = sensors?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (accelerometer == null) {
            EventLog.add("RIDE", "No accelerometer, so the ride isn't recorded")
            return
        }
        session = Session(accelerometer)
        EventLog.add("RIDE", "Recording the ride's motion (one line a second, no places), for a future crash detector")
    }

    fun stop() {
        session?.end()
        session = null
    }

    private inner class Session(accelerometer: Sensor) : SensorEventListener, LocationListener {
        private val zone = ZoneId.systemDefault()
        private val thread = HandlerThread("ride-recorder").also { it.start() }
        private val handler = Handler(thread.looper)

        /** Wall-clock time minus the sensors' clock (time since the phone started), in ms. */
        private val clockOffsetMs = System.currentTimeMillis() - SystemClock.elapsedRealtimeNanos() / 1_000_000

        // Used on this recording's thread only.
        private val summary = RideSummary()
        private val totals = RideTotals()
        private val waiting = mutableListOf<RideSecond>()
        private var lastJoltLogAt = 0L

        @Volatile
        private var open = true

        init {
            handler.post { deleteOldFiles() }
            sensors.registerListener(this, accelerometer, SAMPLE_US, handler)
            sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE)?.let { sensors.registerListener(this, it, SAMPLE_US, handler) }
            // Speed only from fixes other apps ask for (Google Maps while navigating): no extra GPS, no battery cost.
            if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                runCatching { locations?.requestLocationUpdates(LocationManager.PASSIVE_PROVIDER, 1_000L, 0f, this, thread.looper) }
            }
        }

        fun end() {
            open = false
            sensors.unregisterListener(this)
            runCatching { locations?.removeUpdates(this) }
            handler.post {
                summary.flush()?.let(::keep)
                write()
                if (totals.seconds > 0) EventLog.add("RIDE", totals.describe(zone))
                thread.quitSafely()
            }
        }

        override fun onSensorChanged(event: SensorEvent) {
            if (!open) return
            val at = clockOffsetMs + event.timestamp / 1_000_000
            val v = event.values
            when (event.sensor.type) {
                Sensor.TYPE_ACCELEROMETER -> summary.accel(at, v[0], v[1], v[2])?.let(::keep)
                Sensor.TYPE_GYROSCOPE -> summary.gyro(at, v[0], v[1], v[2])
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

        override fun onLocationChanged(location: Location) {
            // Only a fresh fix with a speed counts (an old one would be from before the ride).
            val ageMs = (SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos) / 1_000_000
            if (open && location.hasSpeed() && ageMs < 3_000) summary.speed(location.speed * 3.6)
        }

        private fun keep(second: RideSecond) {
            waiting += second
            if (totals.add(second) && second.at - lastJoltLogAt >= JOLT_LOG_EVERY_MS) {
                lastJoltLogAt = second.at
                EventLog.add("RIDE", "Jolt: ${"%.1f".format(Locale.US, second.peakG)} g" + (second.speedKmh?.let { " at ${it.toInt()} km/h" } ?: ""))
            }
            if (waiting.size >= WRITE_EVERY_SECONDS) write()
        }

        /** Appends the waiting seconds to each one's day file, with the header when a file is new. */
        private fun write() {
            if (waiting.isEmpty()) return
            runCatching {
                waiting.groupBy { RideCsv.localTime(it, zone).toLocalDate() }.forEach { (day, seconds) ->
                    val file = File(context.filesDir, RideCsv.fileName(day))
                    val text = buildString {
                        if (!file.exists()) append(RideCsv.HEADER).append('\n')
                        seconds.forEach { append(RideCsv.line(it, zone)).append('\n') }
                    }
                    file.appendText(text)
                }
            }.onFailure { EventLog.add("RIDE", "Couldn't save the ride data: ${it.message}") }
            waiting.clear()
        }

        private fun deleteOldFiles() {
            val names = context.filesDir.list()?.toList().orEmpty()
            RideCsv.tooOld(names, LocalDate.now(zone)).forEach { File(context.filesDir, it).delete() }
        }
    }

    private companion object {
        /** About 50 readings a second. */
        const val SAMPLE_US = 20_000

        /** Written to the file every 30 seconds (and when recording stops). */
        const val WRITE_EVERY_SECONDS = 30

        /** At most one jolt line in the event log every 30 seconds (the CSV has them all). */
        const val JOLT_LOG_EVERY_MS = 30_000L
    }
}
