package ai.secondsense.app.sensors

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class FallDetectorTest {

    private class Rig {
        var countdowns = 0
        var lastImpact = 0f
        var sos = 0
        val d = FallDetector({ lastImpact = it; countdowns++ }, { sos++ })

        /** Feed samples every 20 ms (50 Hz) from [from] to [to] inclusive. */
        fun feed(from: Long, to: Long, mag: (Long) -> Float) {
            var t = from
            while (t <= to) {
                d.onSample(mag(t), t)
                t += 20
            }
        }
    }

    /** Free fall from 0 ms, impact at 220 ms. */
    private fun Rig.dropAt0() {
        feed(0, 200) { 1f }
        feed(220, 220) { 30f }
    }

    @Test fun normalWalkingDoesNotTrigger() {
        val r = Rig()
        r.feed(0, 30_000) { t -> 9.81f + 3f * sin(t / 100.0).toFloat() }
        assertEquals(0, r.countdowns)
        assertEquals(0, r.sos)
        assertEquals(FallDetector.State.IDLE, r.d.state)
    }

    @Test fun shortDipIsNotFreeFall() {
        val r = Rig()
        r.feed(0, 50) { 1f }        // 50 ms, below the 100 ms minimum
        r.feed(60, 60) { 30f }      // impact straight after: must be ignored
        r.feed(80, 15_000) { 9.81f }
        assertEquals(0, r.countdowns)
        assertEquals(FallDetector.State.IDLE, r.d.state)
    }

    @Test fun slowDropWithoutImpactResetsToIdle() {
        val r = Rig()
        r.feed(0, 1_000) { 1f }
        assertEquals(0, r.countdowns)
        assertEquals(FallDetector.State.IDLE, r.d.state)
    }

    @Test fun impactStartsCountdownImmediately() {
        val r = Rig()
        r.dropAt0()
        assertEquals(1, r.countdowns)
        assertEquals(30f, r.lastImpact, 0.001f)
        assertEquals(FallDetector.State.COUNTDOWN, r.d.state)
        assertEquals(0, r.sos)
    }

    @Test fun countdownRunsTwentySecondsThenSosFires() {
        val r = Rig()
        r.dropAt0()
        r.feed(240, 20_100) { 9.81f }
        assertEquals(0, r.sos)                     // still inside the 20 s countdown
        r.feed(20_120, 20_300) { 9.81f }
        assertEquals(1, r.sos)
        assertEquals(FallDetector.State.IDLE, r.d.state)
    }

    @Test fun cancelDuringCountdownStopsSosAndCoolsDown() {
        val r = Rig()
        r.dropAt0()
        assertTrue(r.d.cancel(5_000))
        r.feed(240, 16_000) { 9.81f }
        assertEquals(0, r.sos)
        // A drop during the 10 s post-cancel cooldown is ignored.
        r.feed(6_000, 6_220) { t -> if (t < 6_200) 1f else 30f }
        assertEquals(1, r.countdowns)
        // After the cooldown, a new drop works again.
        r.feed(16_000, 16_200) { 1f }
        r.feed(16_220, 16_220) { 30f }
        assertEquals(2, r.countdowns)
    }

    @Test fun cancelOutsideCountdownDoesNothing() {
        val r = Rig()
        assertFalse(r.d.cancel(0))
        assertEquals(FallDetector.State.IDLE, r.d.state)
    }
}
