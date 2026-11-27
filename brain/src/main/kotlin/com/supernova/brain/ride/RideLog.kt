package com.supernova.brain.ride

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** One second of a ride as the phone felt it. Pulls are in g: 1 g is lying still, 0 g is falling. */
data class RideSecond(
    /** The start of this second (epoch ms). */
    val at: Long,
    /** How many accelerometer readings it's made of (about 50). */
    val samples: Int,
    /** The strongest pull: a pothole, hard braking, or a crash. */
    val peakG: Double,
    val meanG: Double,
    /** The weakest pull: near 0 g the phone was falling. */
    val minG: Double,
    /** The sharpest change in pull between two readings, in g per second. */
    val jerk: Double,
    /** The fastest turn, in degrees per second (gyroscope), or null without one. */
    val turnDps: Double? = null,
    /** Your speed in km/h, when the phone knew it in this second (a GPS fix from Maps, say). */
    val speedKmh: Double? = null,
)

/**
 * Sums up the motion sensors one second at a time while you ride: about 50 readings a second become one
 * [RideSecond]. This is the raw material for a crash detector built later on real rides; nothing here
 * decides anything or alerts anyone.
 */
class RideSummary {
    private var second = NONE
    private var count = 0
    private var peak = 0.0
    private var sum = 0.0
    private var low = 0.0
    private var jerk = 0.0
    private var lastG = 0.0
    private var lastAt = 0L
    private var hasLast = false
    private var turn: Double? = null
    private var nextTurn: Double? = null
    private var nextTurnSecond = NONE
    private var speed: Double? = null

    /**
     * An accelerometer reading in m/s² at [atMs] (epoch ms), in time order. Returns the second just finished
     * when this reading starts a new one.
     */
    fun accel(atMs: Long, x: Float, y: Float, z: Float): RideSecond? {
        val g = sqrt(x.toDouble() * x + y.toDouble() * y + z.toDouble() * z) / EARTH_G
        val thisSecond = Math.floorDiv(atMs, 1000L)
        var done: RideSecond? = null
        if (thisSecond != second) {
            if (second != NONE && thisSecond < second) return null // out of order: dropped
            done = finish()
            start(thisSecond)
        }
        // Also across the start of a second (a crash doesn't wait for one), but not across a gap in the readings.
        if (hasLast && atMs > lastAt && atMs - lastAt <= MAX_GAP_MS) jerk = max(jerk, abs(g - lastG) * 1000.0 / (atMs - lastAt))
        hasLast = true
        count++
        peak = max(peak, g)
        low = if (count == 1) g else min(low, g)
        sum += g
        lastG = g
        lastAt = atMs
        return done
    }

    /** A gyroscope reading in rad/s. One for the second after the current one waits for it; others are dropped. */
    fun gyro(atMs: Long, x: Float, y: Float, z: Float) {
        val dps = Math.toDegrees(sqrt(x.toDouble() * x + y.toDouble() * y + z.toDouble() * z))
        val itsSecond = Math.floorDiv(atMs, 1000L)
        when {
            itsSecond == second -> turn = max(turn ?: 0.0, dps)
            second == NONE || itsSecond > second -> {
                if (itsSecond != nextTurnSecond) nextTurn = null
                nextTurnSecond = itsSecond
                nextTurn = max(nextTurn ?: 0.0, dps)
            }
        }
    }

    /** Your speed from a location fix, counted in the current second. */
    fun speed(kmh: Double) {
        if (kmh >= 0) speed = max(speed ?: 0.0, kmh)
    }

    /** The second in progress, when recording stops. */
    fun flush(): RideSecond? = finish().also {
        second = NONE
        hasLast = false
        nextTurnSecond = NONE
        nextTurn = null
    }

    private fun start(newSecond: Long) {
        second = newSecond
        count = 0
        peak = 0.0
        sum = 0.0
        low = 0.0
        jerk = 0.0
        turn = nextTurn.takeIf { nextTurnSecond == newSecond }
        nextTurn = null
        nextTurnSecond = NONE
        speed = null
    }

    private fun finish(): RideSecond? {
        if (second == NONE || count == 0) return null
        return RideSecond(second * 1000, count, peak, sum / count, low, jerk, turn, speed)
    }

    companion object {
        const val EARTH_G = 9.80665
        private const val NONE = Long.MIN_VALUE

        /** Readings further apart than this (the sensor paused) aren't compared for the jerk. */
        private const val MAX_GAP_MS = 200L
    }
}

/** What a ride amounted to, for the log when recording stops. */
class RideTotals {
    var seconds = 0
        private set
    var jolts = 0
        private set
    var biggest: RideSecond? = null
        private set
    private var fastest: Double? = null

    /** Counts [s] in; true when it was a jolt ([RideCsv.JOLT_G] or more). */
    fun add(s: RideSecond): Boolean {
        seconds++
        if (s.peakG > (biggest?.peakG ?: 0.0)) biggest = s
        s.speedKmh?.let { fastest = max(fastest ?: 0.0, it) }
        return (s.peakG >= RideCsv.JOLT_G).also { if (it) jolts++ }
    }

    /** "Ride recorded: 42 min, top speed 48 km/h, biggest jolt 4.1 g at 17:23:05, 7 seconds over 3 g." */
    fun describe(zone: ZoneId): String {
        val parts = mutableListOf("Ride recorded: ${(seconds + 30) / 60} min")
        fastest?.let { parts += "top speed ${it.toInt()} km/h" }
        biggest?.let { b ->
            val at = RideCsv.localTime(b, zone).format(DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US))
            parts += "biggest jolt ${"%.1f".format(Locale.US, b.peakG)} g at $at"
        }
        parts += when (jolts) {
            0 -> "no seconds over ${RideCsv.JOLT_G.toInt()} g"
            1 -> "1 second over ${RideCsv.JOLT_G.toInt()} g"
            else -> "$jolts seconds over ${RideCsv.JOLT_G.toInt()} g"
        }
        return parts.joinToString(", ") + "."
    }
}

/** The ride files: one CSV per day ("ride-20261128.csv"), one line per second, kept a week. */
object RideCsv {
    const val HEADER = "time,samples,peak_g,mean_g,min_g,jerk_g_per_s,turn_deg_per_s,speed_kmh"

    /** From this pull up, a second counts as a jolt (logged, and counted in the ride summary). */
    const val JOLT_G = 3.0

    const val KEEP_DAYS = 7L

    private val day = DateTimeFormatter.ofPattern("yyyyMMdd", Locale.US)
    private val clock = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US)

    fun fileName(date: LocalDate): String = "ride-${date.format(day)}.csv"

    /** The day a ride file is for, or null if it isn't one. */
    fun dateOf(fileName: String): LocalDate? =
        Regex("ride-(\\d{8})\\.csv").matchEntire(fileName)?.let { runCatching { LocalDate.parse(it.groupValues[1], day) }.getOrNull() }

    fun localTime(s: RideSecond, zone: ZoneId): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(s.at), zone)

    fun line(s: RideSecond, zone: ZoneId): String = listOf(
        localTime(s, zone).format(clock),
        s.samples.toString(),
        "%.2f".format(Locale.US, s.peakG),
        "%.2f".format(Locale.US, s.meanG),
        "%.2f".format(Locale.US, s.minG),
        "%.1f".format(Locale.US, s.jerk),
        s.turnDps?.let { "%.0f".format(Locale.US, it) }.orEmpty(),
        s.speedKmh?.let { "%.1f".format(Locale.US, it) }.orEmpty(),
    ).joinToString(",")

    /** Ride files older than [KEEP_DAYS] days, to delete. */
    fun tooOld(fileNames: List<String>, today: LocalDate): List<String> =
        fileNames.filter { name -> dateOf(name)?.let { it < today.minusDays(KEEP_DAYS) } == true }
}
