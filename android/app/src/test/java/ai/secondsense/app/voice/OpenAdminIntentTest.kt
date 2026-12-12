package ai.secondsense.app.voice

import ai.secondsense.app.context.AppContext
import org.junit.Assert.assertEquals
import org.junit.Test

/** "open admin panel" must open the admin view; it must not be read as something else. */
class OpenAdminIntentTest {

    @Test
    fun adminPhrases_mapToOpenAdmin() {
        listOf("open admin panel", "show admin", "open the admin portal", "admin dashboard", "show dashboard")
            .forEach { phrase ->
                assertEquals(phrase, VoiceIntent.OpenAdmin,
                    IntentInterpreter.interpret(phrase, AppContext.WALKING))
            }
    }

    @Test
    fun unrelatedPhrases_doNotOpenAdmin() {
        assertEquals(false,
            IntentInterpreter.interpret("what's ahead", AppContext.WALKING) == VoiceIntent.OpenAdmin)
        assertEquals(false,
            IntentInterpreter.interpret("how many rupees", AppContext.WALKING) == VoiceIntent.OpenAdmin)
    }
}
