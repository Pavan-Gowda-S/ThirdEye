package ai.secondsense.app.inference.decode

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Turns a camera [Bitmap] into a square, model-sized float input buffer (letterboxed,
 * aspect-preserving), and remembers the transform so decoded boxes can be mapped back
 * to normalized original-frame coordinates.
 *
 * SHARED across runtimes on purpose: both the TFLite engine and the future QNN engine
 * feed a square RGB float tensor, so this preprocessing is identical for both. The only
 * thing that ever differs per runtime is who consumes the buffer.
 *
 * INVARIANT: this assumes [bitmap] is already UPRIGHT. CameraX ImageAnalysis delivers
 * frames in sensor orientation — the analyzer must rotate by image.imageInfo
 * .rotationDegrees BEFORE calling the engine, or every box (and therefore every pan/
 * azimuth cue) is measured along the wrong axis. See FrameAnalyzer.
 */
object Preprocess {

    /** Ultralytics letterbox pad color (neutral gray) so padding doesn't look like content. */
    private const val PAD = 114

    /**
     * @param scale  original->model scale factor (same for x and y, aspect preserved).
     * @param padX   left padding in model pixels.
     * @param padY   top padding in model pixels.
     * @param size   model input side length (square).
     * @param origW  original bitmap width.
     * @param origH  original bitmap height.
     */
    data class Letterbox(
        val buffer: ByteBuffer,
        val scale: Float,
        val padX: Int,
        val padY: Int,
        val size: Int,
        val origW: Int,
        val origH: Int,
    ) {
        /**
         * Map a box given in MODEL-PIXEL xyxy (0..size) back to NORMALIZED original-frame
         * coordinates (0..1), undoing scale + padding and clamping to frame.
         */
        fun toNormalizedFrame(x1: Float, y1: Float, x2: Float, y2: Float): FloatArray {
            val ox1 = ((x1 - padX) / scale) / origW
            val oy1 = ((y1 - padY) / scale) / origH
            val ox2 = ((x2 - padX) / scale) / origW
            val oy2 = ((y2 - padY) / scale) / origH
            return floatArrayOf(
                ox1.coerceIn(0f, 1f), oy1.coerceIn(0f, 1f),
                ox2.coerceIn(0f, 1f), oy2.coerceIn(0f, 1f),
            )
        }
    }

    /**
     * Letterbox [bitmap] to [size]x[size] and pack an NHWC float32 RGB buffer normalized
     * to [normalizeTo01] (0..1 is the qai-hub float-export convention).
     *
     * @param channelsFirst if the model wants NCHW instead of NHWC, set true. qai-hub
     *                      TFLite exports are NHWC (false); the flag exists so the QNN
     *                      engine can reuse this method if its binary expects NCHW.
     */
    fun letterbox(
        bitmap: Bitmap,
        size: Int,
        normalizeTo01: Boolean = true,
        channelsFirst: Boolean = false,
    ): Letterbox = letterboxRect(
        bitmap = bitmap,
        targetW = size,
        targetH = size,
        normalizeTo01 = normalizeTo01,
        channelsFirst = channelsFirst,
        imageNetNorm = false,
    )

    /**
     * Rectangular letterbox supporting both NHWC and NCHW, and optional ImageNet mean/std
     * normalization (used by LiteRT Depth-Anything-V2 exports).
     */
    fun letterboxRect(
        bitmap: Bitmap,
        targetW: Int,
        targetH: Int,
        normalizeTo01: Boolean = true,
        channelsFirst: Boolean = false,
        imageNetNorm: Boolean = false,
    ): Letterbox {
        val w = bitmap.width
        val h = bitmap.height
        val scale = minOf(targetW.toFloat() / w, targetH.toFloat() / h)
        val newW = Math.round(w * scale)
        val newH = Math.round(h * scale)
        val padX = (targetW - newW) / 2
        val padY = (targetH - newH) / 2

        val scaled = Bitmap.createScaledBitmap(bitmap, newW, newH, true)
        val canvasBmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        Canvas(canvasBmp).apply {
            drawColor(Color.rgb(PAD, PAD, PAD))
            drawBitmap(scaled, null, Rect(padX, padY, padX + newW, padY + newH), null)
        }
        if (scaled !== bitmap) scaled.recycle()

        val pixels = IntArray(targetW * targetH)
        canvasBmp.getPixels(pixels, 0, targetW, 0, 0, targetW, targetH)
        canvasBmp.recycle()

        val buf = ByteBuffer.allocateDirect(targetW * targetH * 3 * 4).order(ByteOrder.nativeOrder())
        val div = if (normalizeTo01 || imageNetNorm) 255f else 1f
        val meanR = 0.485f; val meanG = 0.456f; val meanB = 0.406f
        val stdR = 0.229f; val stdG = 0.224f; val stdB = 0.225f

        if (!channelsFirst) {
            for (p in pixels) {
                val r = ((p shr 16) and 0xFF) / div
                val g = ((p shr 8) and 0xFF) / div
                val b = (p and 0xFF) / div
                if (imageNetNorm) {
                    buf.putFloat((r - meanR) / stdR)
                    buf.putFloat((g - meanG) / stdG)
                    buf.putFloat((b - meanB) / stdB)
                } else {
                    buf.putFloat(r); buf.putFloat(g); buf.putFloat(b)
                }
            }
        } else {
            for (p in pixels) {
                val r = ((p shr 16) and 0xFF) / div
                buf.putFloat(if (imageNetNorm) (r - meanR) / stdR else r)
            }
            for (p in pixels) {
                val g = ((p shr 8) and 0xFF) / div
                buf.putFloat(if (imageNetNorm) (g - meanG) / stdG else g)
            }
            for (p in pixels) {
                val b = (p and 0xFF) / div
                buf.putFloat(if (imageNetNorm) (b - meanB) / stdB else b)
            }
        }
        buf.rewind()
        return Letterbox(buf, scale, padX, padY, maxOf(targetW, targetH), w, h)
    }
}
