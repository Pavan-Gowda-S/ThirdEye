package ai.secondsense.app.inference

import ai.secondsense.app.inference.decode.DepthSampler
import ai.secondsense.app.inference.decode.MotionTracker
import ai.secondsense.app.inference.decode.RawTensor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase1VisionTest {

    @Test
    fun `DistanceCategory returns UNKNOWN when depth unavailable or low confidence`() {
        assertEquals(DistanceCategory.UNKNOWN, DistanceCategory.from(0.9f, depthAvailable = false))
        assertEquals(DistanceCategory.UNKNOWN, DistanceCategory.from(0.9f, depthAvailable = true, depthConfidence = 0.1f))
        assertEquals(DistanceCategory.VERY_CLOSE, DistanceCategory.from(0.85f, depthAvailable = true, depthConfidence = 0.8f))
        assertEquals(DistanceCategory.NEAR, DistanceCategory.from(0.60f, depthAvailable = true, depthConfidence = 0.8f))
        assertEquals(DistanceCategory.MODERATE, DistanceCategory.from(0.35f, depthAvailable = true, depthConfidence = 0.8f))
        assertEquals(DistanceCategory.FAR, DistanceCategory.from(0.10f, depthAvailable = true, depthConfidence = 0.8f))
    }

    @Test
    fun `DepthSampler handles rectangular 1xHxW maps and reports flat map low confidence`() {
        val sampler = DepthSampler(percentileStride = 1)
        // Shape [1, 2, 4] -> height=2, width=4
        val flat = FloatArray(8) { 0.5f }
        val flatFrame = sampler.parse(RawTensor(flat, intArrayOf(1, 2, 4)))
        assertEquals(4, flatFrame.w)
        assertEquals(2, flatFrame.h)
        assertFalse(flatFrame.valid)
        assertEquals(0f, sampler.confidenceOf(flatFrame), 0.001f)

        val varied = floatArrayOf(0f, 1f, 2f, 3f, 0f, 1f, 2f, 3f)
        val variedFrame = sampler.parse(RawTensor(varied, intArrayOf(1, 2, 4)))
        assertTrue(variedFrame.valid)
        assertTrue(sampler.confidenceOf(variedFrame) > 0.5f)
    }

    @Test
    fun `MotionTracker preserves persistent trackId and increments framesSeen`() {
        val tracker = MotionTracker()
        val box1 = BBox(0.40f, 0.40f, 0.55f, 0.60f)
        val box2 = BBox(0.41f, 0.40f, 0.56f, 0.60f)

        val f1 = tracker.annotate(listOf(Detection("chair", 0.9f, box1, 0.5f)))
        assertEquals(1, f1.size)
        val id1 = f1[0].trackId
        assertTrue(id1 > 0)
        assertEquals(1, f1[0].framesSeen)

        // Frame 2: brief dropout (empty detections) -> track survives grace window
        tracker.annotate(emptyList())

        // Frame 3: same object reappears -> keeps same trackId and increments framesSeen
        val f3 = tracker.annotate(listOf(Detection("chair", 0.9f, box2, 0.52f)))
        assertEquals(id1, f3[0].trackId)
        assertEquals(2, f3[0].framesSeen)
    }
}
