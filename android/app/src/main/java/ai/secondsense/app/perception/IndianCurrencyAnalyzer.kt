package ai.secondsense.app.perception

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Result of analyzing a close-up frame for Indian currency notes and dominant color.
 */
data class CurrencyAnalysisResult(
    val denomination: Int?,
    val confidence: Float,
    val source: String,
    val dominantColor: String,
    val spokenText: String,
)

/**
 * Pure-Kotlin + Android-Bitmap Indian currency note & color analyzer.
 *
 * Combines:
 *  1. Multilingual OCR denomination + Reserve Bank anchor parsing (English + Hindi/Devanagari)
 *     with anti-false-positive guards (won't mistake "Room 100" or "500 mg" for currency).
 *  2. Mahatma Gandhi New Series HSV color-signature matching (₹10 brown, ₹20 greenish-yellow,
 *     ₹50 fluorescent blue, ₹100 lavender, ₹200 bright orange-yellow, ₹500 stone gray).
 *  3. Clean dominant color naming for general close-up inspection ("Blue", "Red", etc.).
 */
object IndianCurrencyAnalyzer {

    private val VALID_DENOMINATIONS = setOf(10, 20, 50, 100, 200, 500, 2000)

    private val NON_CURRENCY_CONTEXT = Regex(
        "\\b(room|flat|house|door|gate|platform|bus|route|sector|floor|page|mg|ml|mcg|km|kg|gram|grams|cm|mm|yr|year|years|tablets?|capsules?|batch|pin|otp)\\b",
        RegexOption.IGNORE_CASE,
    )

    private val BANKNOTE_ANCHORS = listOf(
        "reserve bank of india",
        "bharatiya reserve bank",
        "guaranteed by the central government",
        "i promise to pay",
        "pay the bearer",
        "भारतीय रिज़र्व बैंक",
        "केन्द्रीय सरकार द्वारा प्रत्याभूत",
        "मैं धारक को",
        "अदा करने का वचन",
    )

    data class HsvSample(
        val hueDeg: Float, // 0..360
        val sat: Float,    // 0..1
        val value: Float,  // 0..1
    )

    /**
     * Analyze a camera frame bitmap + optional OCR text.
     * Samples the center 50%x50% region in ~1-2 ms without allocating large arrays.
     */
    fun analyzeBitmap(bitmap: Bitmap, ocrText: String): CurrencyAnalysisResult {
        val hsv = sampleCenterHsv(bitmap)
        return analyze(ocrText = ocrText, centerHsv = hsv)
    }

    /**
     * Pure-Kotlin entry point (unit-testable off-device).
     */
    fun analyze(ocrText: String, centerHsv: HsvSample): CurrencyAnalysisResult {
        val colorName = classifyColorName(centerHsv)
        val text = ocrText.trim()
        val lc = text.lowercase()

        // 1. Check explicit currency-marked denomination in OCR (₹100, Rs 500, 100 rupees, etc.).
        val explicitDenom = extractExplicitDenomination(lc)
        val hasBanknoteAnchor = BANKNOTE_ANCHORS.any { it in lc }
        val colorCandidate = matchNoteByColor(centerHsv)

        if (explicitDenom != null) {
            val boost = if (colorCandidate?.first == explicitDenom || hasBanknoteAnchor) 0.96f else 0.88f
            return CurrencyAnalysisResult(
                denomination = explicitDenom,
                confidence = boost,
                source = if (colorCandidate?.first == explicitDenom) "ocr+color" else "ocr",
                dominantColor = colorName,
                spokenText = "$explicitDenom rupees note.",
            )
        }

        // 2. Banknote anchor visible ("Reserve Bank of India") even if number is folded/obscured ->
        //    use number words/bare number first, then color signature.
        if (hasBanknoteAnchor) {
            val bareNum = extractBareDenomination(lc)
            if (bareNum != null) {
                return CurrencyAnalysisResult(
                    denomination = bareNum,
                    confidence = 0.92f,
                    source = "ocr_anchor",
                    dominantColor = colorName,
                    spokenText = "$bareNum rupees note.",
                )
            }
            if (colorCandidate != null) {
                val (denom, conf) = colorCandidate
                return CurrencyAnalysisResult(
                    denomination = denom,
                    confidence = conf,
                    source = "anchor+color",
                    dominantColor = colorName,
                    spokenText = "Likely $denom rupees note.",
                )
            }
        }

        // 3. Bare number in OCR (e.g. "500" on corner of note) without non-currency context:
        //    only accept if HSV color signature agrees with that exact denomination.
        if (text.isNotEmpty() && !NON_CURRENCY_CONTEXT.containsMatchIn(lc)) {
            val bareNum = extractBareDenomination(lc)
            if (bareNum != null && colorCandidate != null && colorCandidate.first == bareNum) {
                return CurrencyAnalysisResult(
                    denomination = bareNum,
                    confidence = 0.86f,
                    source = "bare_ocr+color",
                    dominantColor = colorName,
                    spokenText = "$bareNum rupees note.",
                )
            }
        }

        return CurrencyAnalysisResult(
            denomination = null,
            confidence = 0f,
            source = "none",
            dominantColor = colorName,
            spokenText = "No currency note detected. Color looks $colorName.",
        )
    }

    internal fun extractExplicitDenomination(lc: String): Int? {
        // Explicit symbol or word: ₹500, Rs. 200, 100 rupees, पचास रुपये, etc.
        val symbolOrWord = Regex(
            "(?:₹|rs\\.?|inr|rupees?)\\s*(10|20|50|100|200|500|2000)\\b|\\b(10|20|50|100|200|500|2000)\\s*(?:rupees?|रुपये|रुपए)\\b",
        ).find(lc)
        if (symbolOrWord != null) {
            val raw = symbolOrWord.groupValues[1].ifEmpty { symbolOrWord.groupValues[2] }
            raw.toIntOrNull()?.takeIf { it in VALID_DENOMINATIONS }?.let { return it }
        }

        // Spelled-out English / Hindi denomination with "rupees" or banknote anchor.
        val hasRupeeContext = "rupee" in lc || "रुपय" in lc || "रुपए" in lc || BANKNOTE_ANCHORS.any { it in lc }
        if (hasRupeeContext) {
            val words = listOf(
                "two thousand" to 2000,
                "five hundred" to 500,
                "पाँच सौ" to 500,
                "पांच सौ" to 500,
                "two hundred" to 200,
                "दो सौ" to 200,
                "one hundred" to 100,
                "एक सौ" to 100,
                "fifty" to 50,
                "पचास" to 50,
                "twenty" to 20,
                "बीस" to 20,
                "ten" to 10,
                "दस" to 10,
            )
            for ((phrase, value) in words) {
                if (phrase in lc) return value
            }
        }
        return null
    }

    /**
     * Every distinct denomination readable across all OCR paragraphs of one frame, in order of
     * first appearance. Used for "how many rupees": several notes in view are each read.
     * Paragraphs with non-currency context (room, mg, km...) are skipped entirely. Bare numbers
     * only count when a banknote anchor or rupee word appears somewhere in the frame text.
     */
    fun denominationsIn(paragraphs: List<String>): List<Int> {
        val frameLc = paragraphs.joinToString(" ").lowercase()
        val frameIsCurrency = BANKNOTE_ANCHORS.any { it in frameLc } || "rupee" in frameLc || "रुपय" in frameLc
        val found = LinkedHashSet<Int>()
        for (p in paragraphs) {
            val lc = p.lowercase()
            if (lc.isBlank() || NON_CURRENCY_CONTEXT.containsMatchIn(lc)) continue
            Regex("(?:₹|rs\\.?|inr|rupees?)\\s*(10|20|50|100|200|500|2000)\\b|\\b(10|20|50|100|200|500|2000)\\s*(?:rupees?|रुपये|रुपए)\\b")
                .findAll(lc)
                .forEach { m -> (m.groupValues[1].ifEmpty { m.groupValues[2] }).toInt().let { found += it } }
            extractExplicitDenomination(lc)?.let { found += it }
            if (frameIsCurrency) {
                Regex("\\b(2000|500|200|100|50|20|10)\\b").findAll(lc)
                    .forEach { found += it.groupValues[1].toInt() }
            }
        }
        return found.filter { it in VALID_DENOMINATIONS }
    }

    /** Spoken answer for "how many rupees" from the denominations read in view. */
    fun spokenForDenominations(denoms: List<Int>): String = when (denoms.size) {
        0 -> "I can't read a rupee amount. Hold the note flat, closer to the camera, in good light."
        1 -> "I can read ${denoms[0]} rupees."
        else -> "I can read " + denoms.dropLast(1).joinToString(", ") { "$it" } +
            " and ${denoms.last()} rupees."
    }

    internal fun extractBareDenomination(lc: String): Int? {
        val matches = Regex("\\b(2000|500|200|100|50|20|10)\\b").findAll(lc)
            .mapNotNull { it.groupValues[1].toIntOrNull() }
            .filter { it in VALID_DENOMINATIONS }
            .toList()
        // If multiple distinct numbers appear (e.g. a phone number or serial), don't guess.
        val distinct = matches.distinct()
        return if (distinct.size == 1) distinct.first() else null
    }

    /**
     * Match Mahatma Gandhi New Series Indian currency colors in HSV space.
     * Returns (denomination, confidence) or null if the color isn't characteristic.
     */
    internal fun matchNoteByColor(hsv: HsvSample): Pair<Int, Float>? {
        val h = hsv.hueDeg
        val s = hsv.sat
        val v = hsv.value

        // ₹500: Stone Gray (low saturation, medium value)
        if (s <= 0.18f && v in 0.30f..0.80f) {
            return 500 to 0.72f
        }
        // ₹50: Fluorescent Cyan-Blue
        if (h in 175f..220f && s >= 0.25f && v >= 0.35f) {
            return 50 to 0.76f
        }
        // ₹100: Lavender / Violet
        if (h in 245f..305f && s in 0.14f..0.62f && v >= 0.32f) {
            return 100 to 0.74f
        }
        // ₹20: Greenish-Yellow
        if (h in 52f..92f && s >= 0.22f && v >= 0.38f) {
            return 20 to 0.74f
        }
        // ₹200: Bright Orange-Yellow (higher saturation & brightness than ₹10)
        if (h in 25f..48f && s >= 0.45f && v >= 0.50f) {
            return 200 to 0.75f
        }
        // ₹10: Chocolate Brown (warm hue, moderate saturation, darker value)
        if (h in 12f..38f && s in 0.20f..0.72f && v in 0.20f..0.65f) {
            return 10 to 0.72f
        }
        return null
    }

    fun classifyColorName(hsv: HsvSample): String {
        val h = hsv.hueDeg
        val s = hsv.sat
        val v = hsv.value

        if (v < 0.18f) return "black"
        if (s < 0.15f) {
            return when {
                v > 0.78f -> "white"
                else -> "gray"
            }
        }
        return when {
            h < 15f || h >= 345f -> "red"
            h < 40f -> if (v < 0.55f && s < 0.70f) "brown" else "orange"
            h < 68f -> "yellow"
            h < 165f -> "green"
            h < 245f -> "blue"
            h < 305f -> "purple"
            else -> "pink"
        }
    }

    fun sampleCenterHsv(bitmap: Bitmap): HsvSample {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return HsvSample(0f, 0f, 0f)

        val xStart = (w * 0.25f).toInt().coerceIn(0, w - 1)
        val xEnd = (w * 0.75f).toInt().coerceIn(xStart + 1, w)
        val yStart = (h * 0.25f).toInt().coerceIn(0, h - 1)
        val yEnd = (h * 0.75f).toInt().coerceIn(yStart + 1, h)
        val stepX = max(1, (xEnd - xStart) / 24)
        val stepY = max(1, (yEnd - yStart) / 24)

        var sumR = 0L
        var sumG = 0L
        var sumB = 0L
        var count = 0

        var y = yStart
        while (y < yEnd) {
            var x = xStart
            while (x < xEnd) {
                val px = bitmap.getPixel(x, y)
                sumR += (px shr 16) and 0xFF
                sumG += (px shr 8) and 0xFF
                sumB += px and 0xFF
                count++
                x += stepX
            }
            y += stepY
        }
        if (count == 0) return HsvSample(0f, 0f, 0f)
        val r = (sumR / count) / 255f
        val g = (sumG / count) / 255f
        val b = (sumB / count) / 255f
        return rgbToHsv(r, g, b)
    }

    internal fun rgbToHsv(r: Float, g: Float, b: Float): HsvSample {
        val cMax = max(r, max(g, b))
        val cMin = min(r, min(g, b))
        val delta = cMax - cMin

        val hue = when {
            delta < 1e-5f -> 0f
            abs(cMax - r) < 1e-5f -> 60f * (((g - b) / delta) % 6f)
            abs(cMax - g) < 1e-5f -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }.let { if (it < 0f) it + 360f else it }

        val sat = if (cMax < 1e-5f) 0f else delta / cMax
        return HsvSample(hueDeg = hue, sat = sat, value = cMax)
    }
}
