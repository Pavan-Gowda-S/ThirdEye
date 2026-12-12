package ai.secondsense.app.perception

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ClassroomSceneTest {
    @Test
    fun seatsPlusDeskLooksLikeClassroom() {
        val msg = ClassroomScene.describe(listOf("chair", "chair", "chair", "dining table", "tv"))
        assertEquals("Looks like a classroom: about 3 seats, 1 desk, a screen.", msg)
    }

    @Test
    fun fewSeatsIsNotAClassroom() {
        assertNull(ClassroomScene.describe(listOf("chair", "person", "bottle")))
    }

    @Test
    fun manySeatsAloneIsAClassroom() {
        val msg = ClassroomScene.describe(List(4) { "bench" })
        assertEquals("Looks like a classroom: about 4 seats.", msg)
    }
}
