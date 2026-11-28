package com.supernova.brain.audio

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Which mic hears "Hey Nova". Each test is a real failure or a measured fact (see WakeMicPolicy), so
 * the helmet can't quietly lose "Hey Nova" again.
 */
class WakeMicTest {
    private val day = 24 * 60 * 60_000L
    private val helmet = WakeSituation(headsetWake = true, headsetMic = true, inPhoneCall = false, musicPlaying = false, nowMs = 10 * day)

    @Test
    fun aHeadsetThatGaveFullQualityIsNeverGivenUpOn() {
        // 27 Nov 2026: after a call and a conversation the R-01's link came back in phone-call quality.
        // 28 Nov: reopening never brought full quality back, and once turned a good link bad (0.143 % → 0.001 %),
        // so its link is left alone.
        val r01 = MicRecord(everFullQuality = true)
        assertEquals(LinkAction.StayOnHeadset, WakeMicPolicy.afterMeasure(narrowband = true, record = r01, reopensThisConnection = 0))
        assertEquals(LinkAction.StayOnHeadset, WakeMicPolicy.afterMeasure(narrowband = true, record = r01, reopensThisConnection = 2))
        // However many bad links follow, "Hey Nova" stays on the helmet.
        var record: MicRecord = r01
        repeat(10) { record = WakeMicPolicy.remember(record, narrowband = true, action = LinkAction.StayOnHeadset, nowMs = helmet.nowMs) }
        assertEquals(WakeMic.HEADSET, WakeMicPolicy.choose(helmet.copy(record = record)).mic)
        assertEquals(WakeMic.HEADSET, WakeMicPolicy.choose(helmet.copy(record = record, narrowbandThisConnection = true)).mic)
    }

    @Test
    fun aNewHeadsetGetsASecondChanceBeforeTheFirstVerdict() {
        // A new headset (or the R-01 after the records were reset) whose first link is bad: reopen it once.
        assertEquals(LinkAction.Reopen(3_000), WakeMicPolicy.afterMeasure(narrowband = true, record = null, reopensThisConnection = 0))
        assertEquals(LinkAction.UsePhoneMic, WakeMicPolicy.afterMeasure(narrowband = true, record = null, reopensThisConnection = 1))
        // One bad connection doesn't count against it for good: the next connection starts on its mic again.
        val once = WakeMicPolicy.remember(null, narrowband = true, action = LinkAction.UsePhoneMic, nowMs = helmet.nowMs)
        assertEquals(WakeMic.PHONE, WakeMicPolicy.choose(helmet.copy(record = once, narrowbandThisConnection = true)).mic)
        assertEquals(WakeMic.HEADSET, WakeMicPolicy.choose(helmet.copy(record = once)).mic)
    }

    @Test
    fun earbudsThatOnlyDoPhoneCallQualityUseThePhoneMicButAreTriedAgainDaily() {
        // HOCO EQ34: phone-call quality only, and the detector caught 0 of 1 "Hey Nova" in it.
        var hoco: MicRecord? = null
        repeat(2) { hoco = WakeMicPolicy.remember(hoco, narrowband = true, action = LinkAction.UsePhoneMic, nowMs = helmet.nowMs) }
        assertEquals(WakeMic.PHONE, WakeMicPolicy.choose(helmet.copy(record = hoco)).mic)
        assertEquals(WakeMic.PHONE, WakeMicPolicy.choose(helmet.copy(record = hoco, nowMs = helmet.nowMs + day - 1)).mic)
        // A day later its mic is measured again, so a wrong verdict can't stick.
        assertEquals(WakeMic.HEADSET, WakeMicPolicy.choose(helmet.copy(record = hoco, nowMs = helmet.nowMs + day)).mic)
    }

    @Test
    fun oneFullQualityMeasurementProtectsAHeadsetForGood() {
        var record: MicRecord? = null
        repeat(2) { record = WakeMicPolicy.remember(record, narrowband = true, action = LinkAction.UsePhoneMic, nowMs = 0) }
        record = WakeMicPolicy.remember(record, narrowband = false, action = LinkAction.Keep, nowMs = 0)
        assertEquals(MicRecord(everFullQuality = true, narrowbandConnections = 0, lastMeasuredMs = 0), record)
        assertEquals(WakeMic.HEADSET, WakeMicPolicy.choose(helmet.copy(record = record)).mic)
        assertEquals(LinkAction.Keep, WakeMicPolicy.afterMeasure(narrowband = false, record = record, reopensThisConnection = 5))
    }

    @Test
    fun musicCallsAndSettings() {
        val r01 = MicRecord(everFullQuality = true)
        // Smart mode: during music the phone mic listens, so music keeps its full quality ...
        assertEquals(WakeMic.PHONE, WakeMicPolicy.choose(helmet.copy(record = r01, musicPlaying = true)).mic)
        // ... unless you chose to keep the headset mic during music.
        assertEquals(WakeMic.HEADSET, WakeMicPolicy.choose(helmet.copy(record = r01, musicPlaying = true, keepHeadsetDuringMusic = true)).mic)
        assertEquals(WakeMic.PHONE, WakeMicPolicy.choose(helmet.copy(record = r01, inPhoneCall = true)).mic)
        assertEquals(WakeMic.PHONE, WakeMicPolicy.choose(helmet.copy(record = r01, headsetWake = false)).mic)
        assertEquals(WakeMic.PHONE, WakeMicPolicy.choose(helmet.copy(headsetMic = false)).mic)
        assertEquals(WakeMic.HEADSET, WakeMicPolicy.choose(helmet).mic) // a headset never measured yet
    }
}
