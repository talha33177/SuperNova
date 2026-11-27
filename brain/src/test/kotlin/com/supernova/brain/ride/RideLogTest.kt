package com.supernova.brain.ride

import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RideLogTest {
    private val dhaka = ZoneId.of("Asia/Dhaka")

    // 17:23:05 in Dhaka on 28 Nov 2026.
    private val t0 = ZonedDateTime.of(2026, 11, 28, 17, 23, 5, 0, dhaka).toInstant().toEpochMilli()
    private val oneG = RideSummary.EARTH_G.toFloat()

    /** One second of readings at 50 a second: [g] at each moment (ms into the second). */
    private fun RideSummary.second(startMs: Long, g: (Int) -> Double = { 1.0 }): RideSecond? {
        var done: RideSecond? = null
        for (i in 0 until 50) accel(startMs + i * 20L, 0f, 0f, (g(i * 20) * RideSummary.EARTH_G).toFloat())?.let { done = it }
        return done
    }

    @Test
    fun aQuietSecond() {
        val ride = RideSummary()
        assertNull(ride.second(t0))
        val first = ride.accel(t0 + 1000, 0f, 0f, oneG)
        assertNotNull(first)
        assertEquals(t0, first.at)
        assertEquals(50, first.samples)
        assertEquals(1.0, first.peakG, 1e-6)
        assertEquals(1.0, first.meanG, 1e-6)
        assertEquals(1.0, first.minG, 1e-6)
        assertEquals(0.0, first.jerk, 1e-6)
        assertNull(first.turnDps)
        assertNull(first.speedKmh)
    }

    @Test
    fun aJoltAndAFall() {
        val ride = RideSummary()
        ride.second(t0) { ms -> if (ms == 500) 4.0 else if (ms == 700) 0.1 else 1.0 }
        val s = ride.flush()!!
        assertEquals(4.0, s.peakG, 1e-6)
        assertEquals(0.1, s.minG, 1e-6)
        assertEquals(150.0, s.jerk, 1e-3) // 1 g to 4 g in 20 ms
        assertTrue(s.meanG > 1.0)
        assertNull(ride.flush()) // nothing left
    }

    @Test
    fun turnsAndSpeed() {
        val ride = RideSummary()
        ride.accel(t0, 0f, 0f, oneG)
        ride.gyro(t0 + 10, 0f, 1f, 0f) // 1 rad/s
        ride.gyro(t0 + 1_010, 0f, 0f, 2f) // next second: waits for it
        ride.speed(32.4)
        val first = ride.accel(t0 + 1_000, 0f, 0f, oneG)!!
        assertEquals(57.3, first.turnDps!!, 0.1)
        assertEquals(32.4, first.speedKmh!!, 1e-6)
        val second = ride.flush()!!
        assertEquals(114.6, second.turnDps!!, 0.1)
        assertNull(second.speedKmh)
    }

    @Test
    fun readingsOutOfOrderOrAfterAGap() {
        val ride = RideSummary()
        ride.accel(t0 + 1_000, 0f, 0f, oneG)
        assertNull(ride.accel(t0, 0f, 0f, 5 * oneG)) // older than the current second: dropped
        // After a 3-second pause in the readings, the jump isn't a jerk.
        val s = ride.accel(t0 + 4_000, 0f, 0f, 3 * oneG)!!
        assertEquals(1.0, s.peakG, 1e-6)
        assertEquals(0.0, ride.flush()!!.jerk, 1e-6)
    }

    @Test
    fun csvLines() {
        val s = RideSecond(t0, 50, 4.0, 1.0612, 0.98, 150.0, 57.29, 32.0)
        assertEquals("17:23:05,50,4.00,1.06,0.98,150.0,57,32.0", RideCsv.line(s, dhaka))
        assertEquals("17:23:05,48,1.20,1.00,0.90,3.5,,", RideCsv.line(RideSecond(t0, 48, 1.2, 1.0, 0.9, 3.5), dhaka))
        assertEquals("time,samples,peak_g,mean_g,min_g,jerk_g_per_s,turn_deg_per_s,speed_kmh", RideCsv.HEADER)
    }

    @Test
    fun filesAreKeptAWeek() {
        val today = LocalDate.of(2026, 11, 28)
        assertEquals("ride-20261128.csv", RideCsv.fileName(today))
        assertEquals(today, RideCsv.dateOf("ride-20261128.csv"))
        assertNull(RideCsv.dateOf("lab-log.txt"))
        assertEquals(
            listOf("ride-20261120.csv"),
            RideCsv.tooOld(listOf("ride-20261120.csv", "ride-20261121.csv", "ride-20261128.csv", "diary.json"), today),
        )
    }

    @Test
    fun rideTotals() {
        val totals = RideTotals()
        repeat(119) { totals.add(RideSecond(t0 + it * 1000L, 50, 1.3, 1.0, 0.8, 4.0)) }
        assertTrue(totals.add(RideSecond(t0 + 200_000, 50, 4.1, 1.2, 0.2, 160.0, speedKmh = 48.6)))
        assertEquals("Ride recorded: 2 min, top speed 48 km/h, biggest jolt 4.1 g at 17:26:25, 1 second over 3 g.", totals.describe(dhaka))
        assertEquals("Ride recorded: 0 min, no seconds over 3 g.", RideTotals().describe(dhaka))
    }
}
