package ai.secondsense.app

import ai.secondsense.app.context.AppContext
import ai.secondsense.app.voice.IntentInterpreter
import ai.secondsense.app.voice.VoiceIntent
import org.junit.Assert.assertEquals
import org.junit.Test

/** Kannada voice phrases route to the Kannada OCR intent (recognition itself runs in kn-IN). */
class KannadaVoiceTest {
    @Test fun englishKannadaPhrasesRouteToReadKannada() {
        assertEquals(VoiceIntent.ReadKannada, IntentInterpreter.interpret("read kannada", AppContext.HOME))
    }

    @Test fun switchToKannadaListeningAndBackToEnglish() {
        assertEquals(VoiceIntent.SetKannadaListen, IntentInterpreter.interpret("switch to kannada", AppContext.HOME))
        assertEquals(VoiceIntent.SetKannadaListen, IntentInterpreter.interpret("ಕನ್ನಡದಲ್ಲಿ ಕೇಳು", AppContext.HOME))
        assertEquals(VoiceIntent.SetLanguage(hindi = false), IntentInterpreter.interpret("speak english", AppContext.HOME))
        assertEquals(VoiceIntent.SetLanguage(hindi = false), IntentInterpreter.interpret("ಇಂಗ್ಲಿಷ್", AppContext.HOME))
    }

    @Test fun kannadaScriptPhrasesRouteToReadKannada() {
        assertEquals(VoiceIntent.ReadKannada, IntentInterpreter.interpret("ಕನ್ನಡ ಓದು", AppContext.HOME))
        assertEquals(VoiceIntent.ReadKannada, IntentInterpreter.interpret("ಕನ್ನಡದಲ್ಲಿ ಓದಿ", AppContext.HOME))
    }
}
