package ai.secondsense.app.inference

import ai.secondsense.app.inference.decode.Preprocess
import ai.secondsense.app.inference.decode.RawTensor
import ai.secondsense.app.inference.decode.YoloDecoder
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer

/** One-class stairs head [1,5,N] (cx,cy,w,h,score) must decode with numClasses = 1. */
class StairsDecodeTest {

    private val identity = Preprocess.Letterbox(
        buffer = ByteBuffer.allocate(0), scale = 1f, padX = 0, padY = 0,
        size = 320, origW = 320, origH = 320,
    )

    @Test
    fun oneClassHead_keepsConfidentAnchorOnly() {
        // channels-first: 5 rows x 2 anchors. Anchor 0 is a stairs hit (0.9), anchor 1 is noise (0.1).
        val data = floatArrayOf(
            160f, 40f,   // cx
            160f, 40f,   // cy
            100f, 20f,   // w
            100f, 20f,   // h
            0.9f, 0.1f,  // score (class 0 = stairs)
        )
        val dets = YoloDecoder.decode(
            listOf(RawTensor(data, intArrayOf(1, 5, 2))), identity,
            confThresh = 0.25f, iouThresh = 0.5f, numClasses = 1,
        )
        assertEquals(1, dets.size)
        assertEquals(0.9f, dets[0].score, 1e-6f)
        assertEquals(0, dets[0].cocoIndex)
    }
}
