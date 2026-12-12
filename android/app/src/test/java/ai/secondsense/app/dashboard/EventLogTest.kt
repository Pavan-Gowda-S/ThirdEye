package ai.secondsense.app.dashboard

import org.junit.Assert.assertEquals
import org.junit.Test

class EventLogTest {

    @Test
    fun newestFirst_andCapacityDropsOldest() {
        val log = EventLog(capacity = 3)
        log.add("speech", "a", 1L)
        log.add("alarm", "b", 2L)
        log.add("hazard", "c", 3L)
        log.add("mode", "d", 4L)
        assertEquals(listOf("d", "c", "b"), log.newestFirst().map { it.text })
    }

    @Test
    fun keepsKindAndTime() {
        val log = EventLog()
        log.add("speech", "Chair ahead", 500L)
        val e = log.newestFirst().single()
        assertEquals("speech", e.kind)
        assertEquals(500L, e.atMs)
    }
}
