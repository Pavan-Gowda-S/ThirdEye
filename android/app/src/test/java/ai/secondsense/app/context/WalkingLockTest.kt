package ai.secondsense.app.context

import ai.secondsense.app.output.BeepGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A spoken "walking mode" must hold through sensor suggestions; beeps must not machine-gun. */
class WalkingLockTest {

    private val hour = 60 * 60_000L

    @Test
    fun walkingLock_ignoresStandingSuggestionsForHours() {
        val cm = ContextManager()
        cm.set(AppContext.WALKING, nowMs = 0L, announce = false, lockMs = 6 * hour)
        // Pedometer misses steps for 30 minutes and keeps suggesting STANDING.
        var t = 0L
        while (t <= 30 * 60_000L) {
            cm.suggest(AppContext.STANDING, t)
            t += 1_000L
        }
        assertEquals(AppContext.WALKING, cm.context)
    }

    @Test
    fun defaultLock_stillReleasesToSensorsAfterFiveMinutes() {
        val cm = ContextManager()
        cm.set(AppContext.WALKING, nowMs = 0L, announce = false)
        var t = 0L
        while (t <= 6 * 60_000L) {
            cm.suggest(AppContext.STANDING, t)
            t += 1_000L
        }
        assertEquals(AppContext.STANDING, cm.context)
    }

    @Test
    fun beepGate_blocksRepeatsInsideGapOnly() {
        val g = BeepGate(minGapMs = 1_200L)
        assertTrue(g.allow(0L))
        assertFalse(g.allow(500L))
        assertFalse(g.allow(1_199L))
        assertTrue(g.allow(1_200L))
    }
}
