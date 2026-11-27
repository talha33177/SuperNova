package com.supernova.brain.audio

/** Which mic listens for "Hey Nova". */
enum class WakeMic { HEADSET, PHONE }

/** What Nova remembers about one headset's mic, kept on the phone. */
data class MicRecord(
    /** It has given full quality at least once: it can, so a phone-call-quality link is just a bad link. */
    val everFullQuality: Boolean = false,
    /** Connections in a row on which it gave only phone-call quality, even after reopening the link. */
    val narrowbandConnections: Int = 0,
    /** When its mic was last measured (epoch ms): one that's been given up on is tried again once a day. */
    val lastMeasuredMs: Long = 0,
) {
    /** Only ever phone-call quality, confirmed on separate connections: its mic can't hear "Hey Nova". */
    val onlyNarrowband: Boolean get() = !everFullQuality && narrowbandConnections >= WakeMicPolicy.NARROWBAND_CONNECTIONS
}

/** Everything that decides which mic should listen, right now. */
data class WakeSituation(
    /** "Hear "Hey Nova" through the headset" in Settings. */
    val headsetWake: Boolean,
    /** A connected headset offers a mic link. */
    val headsetMic: Boolean,
    val inPhoneCall: Boolean,
    val musicPlaying: Boolean,
    /** "Keep listening through the headset during music" in Settings (music then sounds like a phone call). */
    val keepHeadsetDuringMusic: Boolean = false,
    /** What Nova knows about the connected headset's mic, null if it was never measured. */
    val record: MicRecord? = null,
    /** On this connection its mic gave only phone-call quality, even after reopening the link. */
    val narrowbandThisConnection: Boolean = false,
    val nowMs: Long = 0,
)

/** The mic to use, and why, in words for the log. */
data class WakeChoice(val mic: WakeMic, val why: String)

/** What to do after measuring the headset mic's quality on a link. */
sealed interface LinkAction {
    /** Full quality: carry on. */
    data object Keep : LinkAction

    /** Phone-call quality: close the link and open it again after [waitMs], hoping for full quality. */
    data class Reopen(val waitMs: Long) : LinkAction

    /** Still phone-call quality, but this headset can do better: stay on its mic, which still hears "Hey Nova" often. */
    data object StayOnHeadset : LinkAction

    /** Only ever phone-call quality: the phone's mic listens for the rest of this connection. */
    data object UsePhoneMic : LinkAction
}

/**
 * Which mic listens for "Hey Nova", decided in one place and tested, because guessing it wrong made
 * "Hey Nova" deaf on the helmet three times:
 *
 * - 25 Nov 2026: one phone-call-quality measurement of the R-01 helmet was saved for good, and "Hey Nova"
 *   used the pocketed phone mic for two days.
 * - 27 Nov 2026: the newer "twice in a row" rule did the same, after a phone call and a conversation each
 *   brought the R-01's link back in phone-call quality.
 *
 * Measured on real recordings with the app's detector: the R-01 at full quality caught "Hey Nova" 2 of 2;
 * a real phone-call-quality R-01 link (wake-last2.wav) caught it too; the HOCO EQ34 earbuds, which only
 * do phone-call quality, 0 of 1. The phone's mic in a pocket under a helmet hardly ever hears it. So:
 * stay on the headset mic unless its mic is proven hopeless, never give up on a headset that has given
 * full quality, and look again once a day even at one that has been given up on.
 */
object WakeMicPolicy {
    /** Connections in a row of phone-call quality only (each after reopening) before a headset is given up on. */
    const val NARROWBAND_CONNECTIONS = 2

    /** A headset that has been given up on is tried again after this long. */
    const val LOOK_AGAIN_MS = 24 * 60 * 60_000L

    fun choose(s: WakeSituation): WakeChoice = when {
        !s.headsetWake -> WakeChoice(WakeMic.PHONE, "listening through the headset is off in Settings")
        !s.headsetMic -> WakeChoice(WakeMic.PHONE, "no headset with a mic is connected")
        s.inPhoneCall -> WakeChoice(WakeMic.PHONE, "a phone call is using the headset")
        s.musicPlaying && !s.keepHeadsetDuringMusic ->
            WakeChoice(WakeMic.PHONE, "music is playing, and the headset mic would make it sound like a phone call")
        s.record?.everFullQuality == true -> WakeChoice(WakeMic.HEADSET, "this headset's mic can give full quality")
        s.narrowbandThisConnection ->
            WakeChoice(WakeMic.PHONE, "this headset's mic gives only phone-call quality on this connection, even after reopening it")
        s.record?.onlyNarrowband == true && s.nowMs - s.record.lastMeasuredMs < LOOK_AGAIN_MS ->
            WakeChoice(WakeMic.PHONE, "this headset's mic has only ever given phone-call quality (it's tried again once a day)")
        else -> WakeChoice(WakeMic.HEADSET, "a headset is connected")
    }

    /**
     * After measuring the headset mic on a link: reopen a phone-call-quality link to try for full quality
     * (twice for a headset that has given full quality before, once for any other), then stay on the
     * headset unless it has never given full quality.
     */
    fun afterMeasure(narrowband: Boolean, record: MicRecord?, reopensThisConnection: Int): LinkAction {
        if (!narrowband) return LinkAction.Keep
        val canDoFull = record?.everFullQuality == true
        val maxReopens = if (canDoFull) 2 else 1
        return when {
            reopensThisConnection < maxReopens -> LinkAction.Reopen(if (reopensThisConnection == 0) 3_000 else 10_000)
            canDoFull -> LinkAction.StayOnHeadset
            else -> LinkAction.UsePhoneMic
        }
    }

    /** The record after a measurement: full quality protects the headset for good; [action] is what was decided. */
    fun remember(record: MicRecord?, narrowband: Boolean, action: LinkAction, nowMs: Long): MicRecord {
        val before = record ?: MicRecord()
        return when {
            !narrowband -> MicRecord(everFullQuality = true, narrowbandConnections = 0, lastMeasuredMs = nowMs)
            action == LinkAction.UsePhoneMic -> before.copy(narrowbandConnections = before.narrowbandConnections + 1, lastMeasuredMs = nowMs)
            else -> before.copy(lastMeasuredMs = nowMs)
        }
    }
}
