package ai.secondsense.app.voice

import ai.secondsense.app.context.AppContext
import ai.secondsense.app.inference.BBox
import ai.secondsense.app.inference.Detection
import ai.secondsense.app.inference.DistanceCategory
import ai.secondsense.app.inference.FrameResult
import ai.secondsense.app.priority.ObjectPriorityEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase3VoiceTest {

    @Test
    fun `interprets conversation and reading control intents`() {
        assertEquals(VoiceIntent.SpeechRate(faster = true), IntentInterpreter.interpret("read faster", AppContext.WALKING))
        assertEquals(VoiceIntent.SpeechRate(faster = false), IntentInterpreter.interpret("speak slower", AppContext.HOME))
        assertEquals(VoiceIntent.StopSpeaking, IntentInterpreter.interpret("stop reading", AppContext.HOME))
        assertEquals(VoiceIntent.ExplainMore, IntentInterpreter.interpret("explain more", AppContext.STANDING))
        assertEquals(VoiceIntent.ShorterAnswer, IntentInterpreter.interpret("give a shorter answer", AppContext.WALKING))
    }

    @Test
    fun `SpeechRecognizer default transcribeWithStatus returns honest statuses`() {
        val unready = object : SpeechRecognizer {
            override fun isReady(): Boolean = false
            override fun transcribe(pcm: ShortArray, sampleRate: Int): String? = null
        }
        assertEquals(VoiceCaptureStatus.NOT_READY, unready.transcribeWithStatus(ShortArray(0), 16000, "hi-IN").status)

        val okRec = object : SpeechRecognizer {
            override fun isReady(): Boolean = true
            override fun transcribe(pcm: ShortArray, sampleRate: Int): String? = "find my keys"
        }
        val outcome = okRec.transcribeWithStatus(ShortArray(0), 16000, "en-IN")
        assertEquals(VoiceCaptureStatus.OK, outcome.status)
        assertTrue(outcome.transcript == "find my keys")
    }

    @Test
    fun `SceneQuestionAnswerer answers left, right, moving, and presence queries`() {
        val leftPerson = Detection(
            label = "person", score = 0.9f, box = BBox(0.05f, 0.30f, 0.25f, 0.85f),
            proximity = 0.60f, distanceCategory = DistanceCategory.NEAR, depthConfidence = 0.9f,
            moving = true, approaching = 0.25f, framesSeen = 3,
        )
        val frame = FrameResult(listOf(leftPerson), 640, 480, 10L)
        val assessment = ObjectPriorityEngine().assess(frame, AppContext.WALKING)

        assertEquals(VoiceIntent.SceneQuery(SceneQueryType.LEFT), IntentInterpreter.interpret("what is on my left", AppContext.WALKING))
        assertEquals(VoiceIntent.SceneQuery(SceneQueryType.MOVING), IntentInterpreter.interpret("is anything moving nearby", AppContext.WALKING))
        assertEquals(VoiceIntent.SceneQuery(SceneQueryType.COUNT_OR_CHECK, "person"), IntentInterpreter.interpret("is there a person", AppContext.WALKING))

        val leftAns = SceneQuestionAnswerer.answer(SceneQueryType.LEFT, null, frame, assessment)
        assertTrue(leftAns.contains("person"))
        val rightAns = SceneQuestionAnswerer.answer(SceneQueryType.RIGHT, null, frame, assessment)
        assertTrue(rightAns.contains("Nothing detected on your right"))
    }

    @Test
    fun `SpeechCoordinator drops passive chatter during voice session and user hold`() {
        val coord = SpeechCoordinator(userHoldMs = 3_000L, passiveGapMs = 2_500L)
        coord.voiceSessionActive = true

        assertEquals(SpeechAction.DROP, coord.decide(SpeechPriority.NAVIGATION_ALERT, isTtsSpeaking = false, nowMs = 1_000L))
        assertEquals(SpeechAction.DROP, coord.decide(SpeechPriority.PASSIVE_AUX, isTtsSpeaking = false, nowMs = 1_000L))
        assertEquals(SpeechAction.FLUSH_AND_SPEAK, coord.decide(SpeechPriority.CRITICAL_HAZARD, isTtsSpeaking = false, nowMs = 1_000L))

        coord.voiceSessionActive = false
        assertEquals(SpeechAction.FLUSH_AND_SPEAK, coord.decide(SpeechPriority.USER_RESPONSE, isTtsSpeaking = false, nowMs = 2_000L))
        // Within 3s hold -> passive alerts are dropped so user answer finishes cleanly
        assertEquals(SpeechAction.DROP, coord.decide(SpeechPriority.NAVIGATION_ALERT, isTtsSpeaking = false, nowMs = 4_000L))
        // After 3s hold and not speaking -> passive alert is allowed
        assertEquals(SpeechAction.FLUSH_AND_SPEAK, coord.decide(SpeechPriority.NAVIGATION_ALERT, isTtsSpeaking = false, nowMs = 5_500L))
    }
}
