package ai.secondsense.app.perception

enum class ReadingCategory {
    GENERAL,
    MEDICINE_LABEL,
    BUS_OR_SIGNBOARD,
    CURRENCY_TEXT,
}

data class FormattedReading(
    val category: ReadingCategory,
    val spokenText: String,
)

/**
 * Lightweight deterministic helpers for medicine labels (faithful readback only),
 * bus/route boards, and printed currency text.
 */
object ReadingHelper {

    fun classifyAndFormat(rawText: String): FormattedReading {
        val text = rawText.trim()
        val lc = text.lowercase()

        // 1. Medicine labels — read faithfully, never advise dosage.
        if (Regex("\\b(\\d+\\s?(mg|ml|mcg)|tablet|tablets|capsule|capsules|exp|expiry|batch|dosage|syrup)\\b")
                .containsMatchIn(lc)
        ) {
            return FormattedReading(
                category = ReadingCategory.MEDICINE_LABEL,
                spokenText = "Medicine label. $text",
            )
        }

        // 2. Printed Indian currency text — only when explicit denomination text is present.
        val currencyMatch = Regex("(₹|rs\\.?|rupees?)\\s*(10|20|50|100|200|500)\\b|\\b(10|20|50|100|200|500)\\s*(rupees?)\\b")
            .find(lc)
        if ("reserve bank of india" in lc || currencyMatch != null) {
            return FormattedReading(
                category = ReadingCategory.CURRENCY_TEXT,
                spokenText = "Currency text detected. $text",
            )
        }

        // 3. Bus / platform / route signboards.
        if (Regex("\\b(bus|route|platform|gate|exit|entrance|bmtc|ksrtc|metro)\\b").containsMatchIn(lc)) {
            return FormattedReading(
                category = ReadingCategory.BUS_OR_SIGNBOARD,
                spokenText = "Signboard. $text",
            )
        }

        return FormattedReading(
            category = ReadingCategory.GENERAL,
            spokenText = text,
        )
    }

    fun containsKannada(text: String): Boolean =
        text.any { it in '\u0C80'..'\u0CFF' }
}
