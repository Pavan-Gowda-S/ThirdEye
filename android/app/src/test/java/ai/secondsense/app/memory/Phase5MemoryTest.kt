package ai.secondsense.app.memory

import ai.secondsense.app.ar.OccupancyGrid
import ai.secondsense.app.ar.OccupancyRouter
import ai.secondsense.app.context.AppContext
import ai.secondsense.app.inference.DistanceCategory
import ai.secondsense.app.voice.IntentInterpreter
import ai.secondsense.app.voice.VoiceIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Phase5MemoryTest {

    @Test
    fun `SpatialMemoryStore persists objects and rooms and flags movable uncertainty`() {
        val tmp = File.createTempFile("spatial_mem_test", ".json").apply { deleteOnExit() }
        val store1 = SpatialMemoryStore(tmp)
        store1.rememberRoom("bedroom", listOf("bed", "chair"), 1_000L)
        store1.recordObject("keys", "bedroom", "to your right", DistanceCategory.NEAR, 0.9f, 1_000L)

        // Reload from disk in a fresh instance
        val store2 = SpatialMemoryStore(tmp)
        assertEquals(1, store2.roomCount())
        assertNotNull(store2.getRoom("bedroom"))

        val phrase = store2.recallPersistedPhrase("keys", 121_000L)
        assertNotNull(phrase)
        assertTrue(phrase!!.contains("2 minutes ago"))
        assertTrue(phrase.contains("bedroom"))
        assertTrue(phrase.contains("may no longer be there"))

        assertTrue(store2.forgetRoom("bedroom"))
        assertEquals(0, store2.roomCount())
    }

    @Test
    fun `OccupancyRouter finds A-star path around blocked cells and rejects blocked goal`() {
        val grid = OccupancyGrid(cells = 16, cellM = 0.5f)
        // Mark a free corridor and a blocked wall across x = 0.5m
        for (x in -2..2) {
            for (z in -2..2) {
                repeat(4) { grid.voteFree(x * 0.5f, z * 0.5f) }
            }
        }
        repeat(5) { grid.voteBlocked(0.5f, 0f) }

        val plan = OccupancyRouter.planRoute(grid, startX = 0f, startZ = 0f, goalX = 1.0f, goalZ = 0f)
        assertTrue(plan.reachable)
        assertTrue(plan.waypointsWorldXZ.size >= 3)

        val blockedPlan = OccupancyRouter.planRoute(grid, startX = 0f, startZ = 0f, goalX = 0.5f, goalZ = 0f)
        assertFalse(blockedPlan.reachable)
    }

    @Test
    fun `IntentInterpreter parses room memory commands`() {
        assertEquals(VoiceIntent.RememberRoom("bedroom"), IntentInterpreter.interpret("name this room bedroom", AppContext.HOME))
        assertEquals(VoiceIntent.RememberRoom(null), IntentInterpreter.interpret("remember this room", AppContext.HOME))
        assertEquals(VoiceIntent.ForgetRoom(null), IntentInterpreter.interpret("forget this room", AppContext.HOME))
        assertEquals(VoiceIntent.WhereIsRoom("kitchen"), IntentInterpreter.interpret("where is the kitchen", AppContext.HOME))
    }
}
