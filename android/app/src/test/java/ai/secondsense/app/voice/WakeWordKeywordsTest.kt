package ai.secondsense.app.voice

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** Phase 4 — the wake phrase pieces and the model files the native KWS needs must be in assets. */
class WakeWordKeywordsTest {
    private val kws = File("src/main/assets/kws")

    @Test
    fun everyKeywordPieceExistsInModelTokens() {
        val tokens = File(kws, "tokens.txt").readLines(Charsets.UTF_8)
            .map { it.trim().substringBefore(' ') }.toSet()
        val line = File(kws, "keywords.txt").readLines(Charsets.UTF_8).single { it.isNotBlank() }
        val pieces = line.trim().split(' ').filter { it.isNotEmpty() }
        assertTrue("no pieces in keyword line", pieces.isNotEmpty())
        val unknown = pieces.filterNot { it in tokens }
        assertTrue("pieces not in model vocabulary: $unknown", unknown.isEmpty())
    }

    @Test
    fun modelFilesArePresent() {
        for (name in listOf("encoder.onnx", "decoder.onnx", "joiner.onnx", "tokens.txt", "bpe.model")) {
            assertTrue("missing $name", File(kws, name).length() > 0)
        }
    }
}
