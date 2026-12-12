package ai.secondsense.app.family

import ai.secondsense.app.context.AppContext
import ai.secondsense.app.voice.IntentInterpreter
import ai.secondsense.app.voice.VoiceIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Phase6FamilyTest {

    @Test
    fun `FamilyConnectStore persists contacts, Safe Arrival trips, and unread notes`() {
        val tmp = File.createTempFile("family_connect_test", ".json").apply { deleteOnExit() }
        val store1 = FamilyConnectStore(tmp)
        store1.saveContact("Amma", "mother", "+15550100", isEmergency = true)
        store1.startSafeArrival("college", expectedMinutes = 20, nowMs = 1_000L)
        store1.addNote("Amma", "Take your umbrella", nowMs = 2_000L)

        val store2 = FamilyConnectStore(tmp)
        assertEquals(1, store2.contactCount())
        assertEquals("Amma", store2.findContact("mother")?.name)
        assertEquals("Amma", store2.emergencyContact()?.name)

        // Not due at 10 minutes
        assertNull(store2.checkDuePrompt(1_000L + 10 * 60_000L))
        // Due at 21 minutes
        val due = store2.checkDuePrompt(1_000L + 21 * 60_000L)
        assertNotNull(due)
        assertTrue(due!!.contains("college"))

        assertNotNull(store2.markArrived())
        assertNull(store2.checkDuePrompt(1_000L + 25 * 60_000L))

        val note = store2.nextUnreadNote()
        assertEquals("Take your umbrella", note?.text)
        assertNull(store2.nextUnreadNote())
    }

    @Test
    fun `IntentInterpreter parses Family Connect and Safe Arrival commands`() {
        assertEquals(
            VoiceIntent.SafeArrivalStart("college", 30),
            IntentInterpreter.interpret("i am going to college", AppContext.WALKING),
        )
        assertEquals(
            VoiceIntent.SafeArrivalDone,
            IntentInterpreter.interpret("i arrived safely", AppContext.HOME),
        )
        assertEquals(
            VoiceIntent.FamilyCheckIn,
            IntentInterpreter.interpret("send my family a check-in", AppContext.WALKING),
        )
        assertEquals(
            VoiceIntent.CallEmergency,
            IntentInterpreter.interpret("call my emergency contact", AppContext.WALKING),
        )
        assertEquals(
            VoiceIntent.ReadFamilyNotes,
            IntentInterpreter.interpret("read family notes", AppContext.HOME),
        )
    }
}
