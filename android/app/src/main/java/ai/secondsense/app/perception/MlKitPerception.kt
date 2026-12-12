package ai.secondsense.app.perception

import android.graphics.Bitmap
import android.util.Log
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Two extra sensing modalities on the SAME camera frame, both fully OFFLINE (bundled ML Kit):
 *
 *  - **Sign / text reading (OCR)** — indoor story: "read the sign", room numbers, bus numbers,
 *    EXIT signs. Two bundled recognizers run on ALTERNATING passes: Latin script and
 *    Devanagari (Hindi — शौचालय / निकास / प्रवेश …). Only center-of-frame text, debounced so it
 *    doesn't machine-gun the same sign. The callback reports which script matched so the
 *    caller can pick a TTS locale / translate.
 *  - **"Person facing you"** — a social-navigation cue no competitor markets: a detected face
 *    whose head is turned toward the camera (small Euler-Y) and is close enough to matter.
 *
 * Throttled hard (every Nth frame, skip while a prior pass is in flight) — ML Kit is async and
 * must never back up the real-time inference loop. Callbacks fire on the main thread.
 */
class MlKitPerception(
    private val onSign: (text: String, isDevanagari: Boolean) -> Unit,
    private val onFacingPerson: () -> Unit,
    private val processEvery: Int = 6,
    private val textCooldownMs: Long = 4_000L,
    private val faceCooldownMs: Long = 5_000L,
    private val facingMaxDeg: Float = 18f,
    private val minFaceFrac: Float = 0.02f,
) {
    private val textClientLatin: TextRecognizer =
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private val textClientDevanagari: TextRecognizer =
        TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
    private val faceClient = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_NONE)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_NONE)
            .build()
    )

    private var frameCounter = 0L
    private val textBusy = AtomicBoolean(false)
    private val faceBusy = AtomicBoolean(false)
    private var useDevanagariNext = false
    private var lastText: String = ""
    private var lastTextAtMs = 0L
    private var lastFaceAtMs = 0L

    /** Feed the current upright camera frame. Cheap + non-blocking; may no-op (throttled). */
    fun offer(frame: Bitmap) {
        if (frameCounter++ % processEvery != 0L) return
        if (frame.isRecycled) return
        val cfg = frame.config ?: Bitmap.Config.ARGB_8888
        val w = frame.width
        val h = frame.height

        if (textBusy.compareAndSet(false, true)) {
            val copy = runCatching { frame.copy(cfg, false) }.getOrNull()
            if (copy == null) {
                textBusy.set(false)
            } else {
                val deva = useDevanagariNext
                useDevanagariNext = !useDevanagariNext
                runText(copy, w, h, deva)
            }
        }
        if (faceBusy.compareAndSet(false, true)) {
            val copy = runCatching { frame.copy(cfg, false) }.getOrNull()
            if (copy == null) faceBusy.set(false) else runFace(copy, w, h)
        }
    }

    private fun runText(bmp: Bitmap, w: Int, h: Int, devanagari: Boolean) {
        val client = if (devanagari) textClientDevanagari else textClientLatin
        client.process(InputImage.fromBitmap(bmp, 0))
            .addOnSuccessListener { result ->
                val center = StringBuilder()
                for (block in result.textBlocks) {
                    val r = block.boundingBox ?: continue
                    val cx = r.centerX().toFloat() / w
                    val cy = r.centerY().toFloat() / h
                    if (cx in 0.22f..0.78f && cy in 0.12f..0.88f) {
                        if (center.isNotEmpty()) center.append(" - ")
                        center.append(block.text.replace('\n', ' ').trim())
                    }
                }
                val text = center.toString().trim()
                val now = System.currentTimeMillis()
                val hasContent = text.length >= 2 &&
                    text.any { it.isLetterOrDigit() || Character.UnicodeBlock.of(it) == DEVA_BLOCK }
                if (hasContent && text != lastText && now - lastTextAtMs > textCooldownMs) {
                    lastText = text
                    lastTextAtMs = now
                    onSign(text, devanagari)
                }
            }
            .addOnFailureListener { Log.w(TAG, "text(${if (devanagari) "deva" else "latin"}): ${it.message}") }
            .addOnCompleteListener { bmp.recycle(); textBusy.set(false) }
    }

    /**
     * One-shot, on-demand OCR for a spoken "read this" (Phase 3 voice intent). Runs BOTH
     * script recognizers on [frame] once, ignores the [offer] throttle / cooldown / dedupe
     * entirely, and reports the longer of the two center-of-frame results (or null / blank when
     * neither finds text). [onResult] fires on the ML Kit callback thread. [frame] is recycled
     * here — pass a copy you no longer need.
     */
    fun readNow(frame: Bitmap, onResult: (text: String?, isDevanagari: Boolean) -> Unit) {
        readBlocksNow(frame) { paragraphs, isDeva ->
            val joined = paragraphs.joinToString(". ").trim().ifEmpty { null }
            onResult(joined, isDeva)
        }
    }

    /**
     * Ordered paragraph-level OCR for full-page / multi-block reading ("next paragraph").
     */
    fun readBlocksNow(frame: Bitmap, onResult: (paragraphs: List<String>, isDevanagari: Boolean) -> Unit) {
        if (frame.isRecycled || isSeverelyBlurred(frame)) {
            runCatching { if (!frame.isRecycled) frame.recycle() }
            onResult(emptyList(), false)
            return
        }
        val w = frame.width.toFloat().coerceAtLeast(1f)
        val h = frame.height.toFloat().coerceAtLeast(1f)
        val results = arrayOfNulls<List<OcrBlock>>(2)
        val done = java.util.concurrent.atomic.AtomicInteger(0)

        fun hasDevanagari(s: String): Boolean =
            s.any { Character.UnicodeBlock.of(it) == DEVA_BLOCK }

        fun iou(a: OcrBlock, b: OcrBlock): Float {
            val ix1 = maxOf(a.left, b.left)
            val iy1 = maxOf(a.top, b.top)
            val ix2 = minOf(a.right, b.right)
            val iy2 = minOf(a.bottom, b.bottom)
            val iw = (ix2 - ix1).coerceAtLeast(0f)
            val ih = (iy2 - iy1).coerceAtLeast(0f)
            val inter = iw * ih
            if (inter <= 0f) return 0f
            val areaA = (a.right - a.left).coerceAtLeast(0f) * (a.bottom - a.top).coerceAtLeast(0f)
            val areaB = (b.right - b.left).coerceAtLeast(0f) * (b.bottom - b.top).coerceAtLeast(0f)
            val union = (areaA + areaB - inter).coerceAtLeast(1e-5f)
            return inter / union
        }

        fun finish() {
            if (done.incrementAndGet() < 2) return
            runCatching { frame.recycle() }
            val latinBlocks = results[0].orEmpty()
            val devaBlocks = results[1].orEmpty().filter { hasDevanagari(it.text) }
            // Keep all Devanagari blocks plus every non-overlapping Latin block so mixed
            // English + Hindi text (e.g. "EXIT / निकास") is preserved in reading order.
            val merged = ArrayList<OcrBlock>(devaBlocks.size + latinBlocks.size)
            merged.addAll(devaBlocks)
            for (lb in latinBlocks) {
                if (devaBlocks.none { db -> iou(lb, db) > 0.35f }) {
                    merged.add(lb)
                }
            }
            val ordered = ReadingSession.orderBlocks(merged)
            val isDeva = devaBlocks.sumOf { it.text.length } > latinBlocks.sumOf { it.text.length }
            onResult(ordered, isDeva)
        }

        fun scan(client: TextRecognizer, slot: Int) {
            client.process(InputImage.fromBitmap(frame, 0))
                .addOnSuccessListener { r ->
                    val blocks = r.textBlocks.mapNotNull { block ->
                        val bb = block.boundingBox ?: return@mapNotNull null
                        if (bb.width() <= 0 || bb.height() <= 0) return@mapNotNull null
                        val lineText = block.lines.mapNotNull { line ->
                            val elems = line.elements
                            val avgConf = elems.mapNotNull { it.confidence }.takeIf { it.isNotEmpty() }?.average()?.toFloat()
                            if (avgConf != null && avgConf < 0.40f) null else line.text
                        }.joinToString(" ").trim()
                        val text = lineText.ifEmpty { block.text }.trim()
                        if (text.isEmpty()) return@mapNotNull null
                        OcrBlock(
                            text = text,
                            left = (bb.left / w).coerceIn(0f, 1f),
                            top = (bb.top / h).coerceIn(0f, 1f),
                            right = (bb.right / w).coerceIn(0f, 1f),
                            bottom = (bb.bottom / h).coerceIn(0f, 1f),
                        )
                    }
                    results[slot] = blocks
                }
                .addOnFailureListener { Log.w(TAG, "readNow slot$slot: ${it.message}") }
                .addOnCompleteListener { finish() }
        }
        scan(textClientLatin, 0)
        scan(textClientDevanagari, 1)
    }

    /** Fast central Laplacian-variance check; rejects completely smeared/covered frames. */
    private fun isSeverelyBlurred(frame: Bitmap): Boolean {
        val w = frame.width
        val h = frame.height
        if (w < 32 || h < 32) return false
        val sw = 64
        val sh = 64
        val scaled = runCatching { Bitmap.createScaledBitmap(frame, sw, sh, true) }.getOrNull() ?: return false
        return try {
            val px = IntArray(sw * sh)
            scaled.getPixels(px, 0, sw, 0, 0, sw, sh)
            fun lum(i: Int): Float {
                val c = px[i]
                return 0.299f * ((c shr 16) and 0xFF) + 0.587f * ((c shr 8) and 0xFF) + 0.114f * (c and 0xFF)
            }
            var sum = 0.0
            var sumSq = 0.0
            var n = 0
            for (y in 8 until sh - 8) {
                for (x in 8 until sw - 8) {
                    val idx = y * sw + x
                    val lap = 4f * lum(idx) - lum(idx - 1) - lum(idx + 1) - lum(idx - sw) - lum(idx + sw)
                    sum += lap
                    sumSq += lap * lap
                    n++
                }
            }
            if (n == 0) false else {
                val mean = sum / n
                val variance = (sumSq / n) - mean * mean
                variance < 10.0
            }
        } finally {
            scaled.recycle()
        }
    }

    private fun runFace(bmp: Bitmap, w: Int, h: Int) {
        faceClient.process(InputImage.fromBitmap(bmp, 0))
            .addOnSuccessListener { faces ->
                val frameArea = (w * h).toFloat()
                val facing = faces.any { f ->
                    val b = f.boundingBox
                    val frac = (b.width().toFloat() * b.height().toFloat()) / frameArea
                    kotlin.math.abs(f.headEulerAngleY) <= facingMaxDeg && frac >= minFaceFrac
                }
                val now = System.currentTimeMillis()
                if (facing && now - lastFaceAtMs > faceCooldownMs) {
                    lastFaceAtMs = now
                    onFacingPerson()
                }
            }
            .addOnFailureListener { Log.w(TAG, "face: ${it.message}") }
            .addOnCompleteListener { bmp.recycle(); faceBusy.set(false) }
    }

    fun close() {
        runCatching { textClientLatin.close() }
        runCatching { textClientDevanagari.close() }
        runCatching { faceClient.close() }
    }

    private companion object {
        const val TAG = "SecondSense/mlkit"
        val DEVA_BLOCK: Character.UnicodeBlock = Character.UnicodeBlock.DEVANAGARI
    }
}

/**
 * UPI payment QR scanning on the bundled (offline) ML Kit barcode model. Asynchronous: the frame
 * is copied, and [onResult] runs on the main thread with the first upi:// payload, or null.
 */
object UpiQrScanner {
    private val client by lazy {
        com.google.mlkit.vision.barcode.BarcodeScanning.getClient(
            com.google.mlkit.vision.barcode.BarcodeScannerOptions.Builder()
                .setBarcodeFormats(com.google.mlkit.vision.barcode.common.Barcode.FORMAT_QR_CODE)
                .build(),
        )
    }

    fun scanUpiQr(frame: Bitmap, onResult: (String?) -> Unit) {
        val copy = runCatching { frame.copy(frame.config ?: Bitmap.Config.ARGB_8888, false) }.getOrNull()
        if (copy == null) { onResult(null); return }
        client.process(com.google.mlkit.vision.common.InputImage.fromBitmap(copy, 0))
            .addOnSuccessListener { codes ->
                copy.recycle()
                onResult(codes.firstOrNull { it.rawValue?.startsWith("upi://", ignoreCase = true) == true }?.rawValue)
            }
            .addOnFailureListener { copy.recycle(); onResult(null) }
    }
}
