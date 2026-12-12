package ai.secondsense.app.sensors

/**
 * Fall detection state machine. Pure Kotlin (no Android imports) so it is unit-tested on the JVM.
 *
 * Feed it accelerometer magnitude (m/s²) with a clock in ms. Sequence: IDLE → FREE_FALL → (impact)
 * → COUNTDOWN (20 s, cancellable by any tap) → SOS. The alert starts at impact, not after a stillness check.
 * Cancel gives a short cooldown; an SOS gives a long one, so it cannot loop. Thresholds are
 * first guesses; tune them from real drops (see the impact log in MainActivity).
 */
class FallDetector(
    private val onCountdownStart: (impactMs2: Float) -> Unit,
    private val onSosTriggered: () -> Unit,
) {
    enum class State { IDLE, FREE_FALL, COUNTDOWN }

    // Sensor thread feeds onSample; the UI thread calls cancel/confirmNow. All are synchronized.
    @Volatile var state: State = State.IDLE
        private set

    private var phaseStartMs = 0L
    private var lowSinceMs = -1L
    private var cooldownUntilMs = 0L

    @Synchronized
    fun onSample(magnitude: Float, nowMs: Long) {
        if (nowMs < cooldownUntilMs) return
        when (state) {
            State.IDLE -> {
                if (magnitude >= FREE_FALL_MS2) { lowSinceMs = -1L; return }
                if (lowSinceMs < 0L) lowSinceMs = nowMs
                if (nowMs - lowSinceMs >= FREE_FALL_MIN_MS) enter(State.FREE_FALL, nowMs)
            }
            State.FREE_FALL -> when {
                magnitude > IMPACT_MS2 -> {
                    enter(State.COUNTDOWN, nowMs)
                    onCountdownStart(magnitude)
                }
                nowMs - phaseStartMs > FREE_FALL_MAX_MS -> reset() // slow drop or no impact
            }
            State.COUNTDOWN -> if (nowMs - phaseStartMs >= COUNTDOWN_MS) trigger(nowMs)
        }
    }

    /** Cancel during the countdown. Returns true if a countdown was actually cancelled. */
    @Synchronized
    fun cancel(nowMs: Long): Boolean {
        if (state != State.COUNTDOWN) return false
        cooldownUntilMs = nowMs + COOLDOWN_AFTER_CANCEL_MS
        reset()
        return true
    }

    private fun enter(next: State, nowMs: Long) {
        state = next
        phaseStartMs = nowMs
    }

    private fun reset() {
        state = State.IDLE
        lowSinceMs = -1L
    }

    private fun trigger(nowMs: Long) {
        cooldownUntilMs = nowMs + COOLDOWN_AFTER_SOS_MS
        reset()
        onSosTriggered()
    }

    companion object {
        const val GRAVITY = 9.81f
        const val FREE_FALL_MS2 = 3.5f
        const val FREE_FALL_MIN_MS = 100L
        const val FREE_FALL_MAX_MS = 800L
        /** Lowered from 24 m/s²: soft surfaces such as a bed produce smaller impact peaks. */
        const val IMPACT_MS2 = 15f
        const val COUNTDOWN_MS = 20_000L
        const val COOLDOWN_AFTER_CANCEL_MS = 10_000L
        const val COOLDOWN_AFTER_SOS_MS = 60_000L
    }
}
