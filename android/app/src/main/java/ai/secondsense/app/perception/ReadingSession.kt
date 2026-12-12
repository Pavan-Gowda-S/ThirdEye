package ai.secondsense.app.perception

import kotlin.math.abs

data class OcrBlock(
    val text: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
)

/**
 * Orders OCR text blocks into natural top-to-bottom, left-to-right reading order
 * and manages paragraph-by-paragraph navigation ("next paragraph", "previous paragraph").
 */
class ReadingSession {
    private var paragraphs: List<String> = emptyList()
    private var currentIndex: Int = 0

    val size: Int get() = paragraphs.size

    fun load(orderedParagraphs: List<String>) {
        paragraphs = orderedParagraphs.filter { it.isNotBlank() }
        currentIndex = 0
    }

    fun current(): String? = paragraphs.getOrNull(currentIndex)

    fun next(): String? {
        if (paragraphs.isEmpty()) return null
        if (currentIndex + 1 >= paragraphs.size) return null
        currentIndex++
        return paragraphs[currentIndex]
    }

    fun previous(): String? {
        if (paragraphs.isEmpty()) return null
        if (currentIndex - 1 < 0) return null
        currentIndex--
        return paragraphs[currentIndex]
    }

    fun hasContent(): Boolean = paragraphs.isNotEmpty()

    companion object {
        /**
         * Sort normalized OCR blocks top-to-bottom (grouping blocks on the same visual line
         * within [rowTolerance] of normalized height) and left-to-right within each line.
         */
        fun orderBlocks(blocks: List<OcrBlock>, rowTolerance: Float = 0.04f): List<String> {
            val clean = blocks.filter { it.text.isNotBlank() }
            if (clean.isEmpty()) return emptyList()

            val sortedByY = clean.sortedBy { it.top }
            val rows = ArrayList<MutableList<OcrBlock>>()
            for (b in sortedByY) {
                val lastRow = rows.lastOrNull()
                if (lastRow != null && abs(b.top - lastRow.first().top) <= rowTolerance) {
                    lastRow += b
                } else {
                    rows += mutableListOf(b)
                }
            }
            return rows.map { row ->
                row.sortedBy { it.left }
                    .joinToString(" ") { it.text.replace('\n', ' ').trim() }
                    .trim()
            }.filter { it.isNotBlank() }
        }
    }
}
