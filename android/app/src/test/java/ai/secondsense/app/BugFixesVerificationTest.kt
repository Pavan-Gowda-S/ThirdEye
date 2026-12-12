package ai.secondsense.app

import ai.secondsense.app.ar.OccupancyGrid
import ai.secondsense.app.ar.OccupancyRouter
import ai.secondsense.app.inference.BBox
import ai.secondsense.app.inference.ConfidenceTier
import ai.secondsense.app.inference.Detection
import ai.secondsense.app.inference.DistanceCategory
import ai.secondsense.app.inference.FrameResult
import ai.secondsense.app.perception.OcrBlock
import ai.secondsense.app.perception.ReadingSession
import ai.secondsense.app.priority.Direction
import ai.secondsense.app.priority.PriorityAssessment
import ai.secondsense.app.priority.PriorityTier
import ai.secondsense.app.priority.PrioritizedObject
import ai.secondsense.app.priority.RecommendedOutput
import ai.secondsense.app.voice.SceneQueryType
import ai.secondsense.app.voice.SceneQuestionAnswerer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BugFixesVerificationTest {

    @Test
    fun staleDepthConfidenceZeroReturnsUnknownDistance() {
        assertEquals(DistanceCategory.UNKNOWN, DistanceCategory.from(0.85f, depthAvailable = true, depthConfidence = 0f))
        assertEquals(DistanceCategory.VERY_CLOSE, DistanceCategory.from(0.85f, depthAvailable = true, depthConfidence = 0.8f))
    }

    @Test
    fun readingSessionOrdersMixedLatinAndDevanagariBlocks() {
        val blocks = listOf(
            OcrBlock("निकास", left = 0.55f, top = 0.20f, right = 0.85f, bottom = 0.30f),
            OcrBlock("EXIT", left = 0.15f, top = 0.20f, right = 0.45f, bottom = 0.30f),
        )
        val ordered = ReadingSession.orderBlocks(blocks)
        assertEquals(listOf("EXIT निकास"), ordered)
    }

    @Test
    fun sceneQuestionAnswererResolvesIndianEnglishPhoneticAliases() {
        val bottleBox = BBox(0.4f, 0.4f, 0.6f, 0.6f)
        val bottle = PrioritizedObject(
            trackId = 1,
            label = "bottle",
            priority = PriorityTier.GENERAL_AWARENESS,
            direction = Direction.AHEAD,
            distanceCategory = DistanceCategory.NEAR,
            confidence = 0.85f,
            depthConfidence = 0.8f,
            walkingPathRelevance = false,
            approaching = false,
            moving = false,
            framesSeen = 3,
            reason = "test",
            recommendedOutput = RecommendedOutput.PASSIVE_CUE,
            spokenSummary = "Bottle near ahead.",
        )
        val assessment = PriorityAssessment(topAlert = null, ranked = listOf(bottle), relationships = emptyList())
        val frame = FrameResult(
            detections = listOf(
                Detection(
                    label = "bottle",
                    score = 0.85f,
                    box = bottleBox,
                    proximity = 0.6f,
                    tier = ConfidenceTier.WHITE,
                )
            ),
            frameWidth = 640,
            frameHeight = 480,
            inferenceMillis = 120L,
            depthAvailable = true,
        )
        val ans = SceneQuestionAnswerer.answer(SceneQueryType.COUNT_OR_CHECK, "portal", frame, assessment)
        assertTrue("Expected bottle match, got: $ans", ans.contains("Bottle", ignoreCase = true))
    }

    @Test
    fun occupancyRouterPlansRouteToSavedLandmarkCell() {
        val grid = OccupancyGrid()
        for (i in 0..8) {
            grid.voteFree(0f, i * 0.25f)
        }
        val plan = OccupancyRouter.planRoute(grid, 0f, 0f, 0f, 2.0f)
        assertTrue(plan.reachable)
        assertTrue(plan.totalMeters >= 1.5f)
    }
}
