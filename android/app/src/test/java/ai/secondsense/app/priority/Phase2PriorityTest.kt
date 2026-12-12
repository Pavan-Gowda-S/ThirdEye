package ai.secondsense.app.priority

import ai.secondsense.app.context.AppContext
import ai.secondsense.app.inference.BBox
import ai.secondsense.app.inference.Detection
import ai.secondsense.app.inference.DistanceCategory
import ai.secondsense.app.inference.FrameResult
import ai.secondsense.app.output.HapticOutput
import ai.secondsense.app.voice.SceneNarrator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase2PriorityTest {

    @Test
    fun `priority is dynamic based on corridor and distance`() {
        val engine = ObjectPriorityEngine()

        // Chair off to the far left, moderate distance -> GENERAL_AWARENESS
        val sideChair = Detection(
            label = "chair",
            score = 0.85f,
            box = BBox(0.02f, 0.40f, 0.18f, 0.75f),
            proximity = 0.35f,
            distanceCategory = DistanceCategory.MODERATE,
            depthConfidence = 0.9f,
            trackId = 1,
            framesSeen = 3,
        )

        // Same chair directly in walking corridor and very close -> IMMEDIATE_HAZARD
        val blockingChair = sideChair.copy(
            box = BBox(0.38f, 0.45f, 0.62f, 0.90f),
            proximity = 0.85f,
            distanceCategory = DistanceCategory.VERY_CLOSE,
            trackId = 2,
        )

        val resSide = engine.assess(FrameResult(listOf(sideChair), 640, 480, 10L), AppContext.WALKING)
        assertEquals(PriorityTier.GENERAL_AWARENESS, resSide.ranked.first().priority)

        val resBlock = engine.assess(FrameResult(listOf(sideChair, blockingChair), 640, 480, 10L), AppContext.WALKING)
        assertEquals(PriorityTier.IMMEDIATE_HAZARD, resBlock.ranked.first().priority)
        assertEquals(2, resBlock.ranked.first().trackId)
        assertEquals(RecommendedOutput.INTERRUPT_SPEECH, resBlock.ranked.first().recommendedOutput)
    }

    @Test
    fun `suppressor blocks duplicate announcements unless priority or distance escalates`() {
        val engine = ObjectPriorityEngine()
        val suppressor = AnnouncementSuppressor(p1CooldownMs = 3000L, p2CooldownMs = 8000L, globalMinIntervalMs = 1500L)

        val navDet = Detection(
            label = "person",
            score = 0.90f,
            box = BBox(0.40f, 0.40f, 0.60f, 0.80f),
            proximity = 0.60f,
            distanceCategory = DistanceCategory.NEAR,
            depthConfidence = 0.9f,
            trackId = 7,
            framesSeen = 3,
        )

        val a1 = engine.assess(FrameResult(listOf(navDet), 640, 480, 10L), AppContext.WALKING)
        assertNotNull(suppressor.selectForSpeech(a1, 1000L))

        // Same track, same priority/distance 2s later -> suppressed
        assertNull(suppressor.selectForSpeech(a1, 3000L))

        // Escalates to VERY_CLOSE (IMMEDIATE_HAZARD) -> interrupts and speaks
        val closerDet = navDet.copy(proximity = 0.85f, distanceCategory = DistanceCategory.VERY_CLOSE)
        val a2 = engine.assess(FrameResult(listOf(closerDet), 640, 480, 10L), AppContext.WALKING)
        val spoken = suppressor.selectForSpeech(a2, 3200L)
        assertNotNull(spoken)
        assertEquals(PriorityTier.IMMEDIATE_HAZARD, spoken?.priority)
    }

    @Test
    fun `derives deterministic scene relationships and enriches SceneNarrator`() {
        val engine = ObjectPriorityEngine()
        val chair = Detection("chair", 0.9f, BBox(0.35f, 0.50f, 0.50f, 0.80f), 0.55f, distanceCategory = DistanceCategory.NEAR, depthConfidence = 0.9f, framesSeen = 2)
        val table = Detection("dining table", 0.9f, BBox(0.45f, 0.50f, 0.70f, 0.85f), 0.58f, distanceCategory = DistanceCategory.NEAR, depthConfidence = 0.9f, framesSeen = 2)
        val frame = FrameResult(listOf(chair, table), 640, 480, 10L)

        val assessment = engine.assess(frame, AppContext.HOME)
        assertTrue(assessment.relationships.any { it.description.contains("chair beside a dining table") })

        val narration = SceneNarrator.describe(frame, assessment)
        assertTrue(narration.contains("chair beside a dining table"))
    }

    @Test
    fun `precautionary haptic waveforms distinguish left, front, and right by pulse count`() {
        val front = HapticOutput.precautionaryWaveform(Direction.AHEAD, DistanceCategory.VERY_CLOSE)!!
        val left = HapticOutput.precautionaryWaveform(Direction.LEFT, DistanceCategory.NEAR)!!
        val right = HapticOutput.precautionaryWaveform(Direction.RIGHT, DistanceCategory.MODERATE)!!

        assertEquals(2, front.first.size) // [0, dur] -> 1 solid pulse
        assertEquals(4, left.first.size)  // [0, p, gap, p] -> 2 pulses
        assertEquals(6, right.first.size) // [0, p, gap, p, gap, p] -> 3 pulses
        assertEquals(255, front.second.last())
        assertEquals(205, left.second.last())
        assertEquals(140, right.second.last())
        assertNull(HapticOutput.precautionaryWaveform(Direction.AHEAD, DistanceCategory.FAR))
    }
}
