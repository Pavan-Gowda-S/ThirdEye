package ai.secondsense.app.output

import android.media.AudioManager
import android.media.ToneGenerator

/**
 * Loud audible alarm for walking mode: an object very close ahead, or a blocked path.
 *
 * Plays on the ALARM stream at the tone generator's maximum level. The phone's own alarm
 * volume still caps the real loudness, and this class never changes that system setting.
 * shortcut: two fixed tones, no per-user volume control; add one if the beep is too loud.
 */
class AlarmBeeper {
    private val tone: ToneGenerator? = runCatching {
        ToneGenerator(AudioManager.STREAM_ALARM, ToneGenerator.MAX_VOLUME)
    }.getOrNull()

    private val closeGate = BeepGate(minGapMs = 1_200L)
    private val blockedGate = BeepGate(minGapMs = 2_500L)

    /** Quick rapid beeps: something is within arm's reach ahead. */
    fun veryClose(nowMs: Long): Boolean {
        if (!closeGate.allow(nowMs)) return false
        tone?.startTone(ToneGenerator.TONE_CDMA_ALERT_NETWORK_LITE, 300)
        return true
    }

    /** One long, low error tone: the path ahead is blocked or the camera cannot see the ground. */
    fun pathBlocked(nowMs: Long): Boolean {
        if (!blockedGate.allow(nowMs)) return false
        tone?.startTone(ToneGenerator.TONE_SUP_ERROR, 700)
        return true
    }

    fun close() {
        tone?.release()
    }
}

/** Minimum gap between two beeps of the same kind. Pure logic, so it can be unit-tested. */
class BeepGate(private val minGapMs: Long) {
    private var lastMs: Long? = null

    fun allow(nowMs: Long): Boolean {
        val last = lastMs
        if (last != null && nowMs - last < minGapMs) return false
        lastMs = nowMs
        return true
    }
}
