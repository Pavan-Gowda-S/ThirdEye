package ai.secondsense.app.voice

import ai.secondsense.app.inference.FrameResult
import ai.secondsense.app.inference.decode.HazardState
import ai.secondsense.app.priority.Direction
import ai.secondsense.app.priority.PriorityAssessment

enum class SceneQueryType {
    LEFT,
    RIGHT,
    MOVING,
    NEAREST,
    PATH_BLOCKED,
    COUNT_OR_CHECK,
}

/**
 * Deterministic, offline Q&A over live perception ([FrameResult] + [PriorityAssessment]).
 * Answers specific spatial/motion/presence questions without waiting for an LLM.
 */
object SceneQuestionAnswerer {

    fun answer(
        queryType: SceneQueryType,
        subject: String?,
        result: FrameResult?,
        assessment: PriorityAssessment?,
    ): String {
        if (result == null) return "Camera is still starting up."
        val ranked = assessment?.ranked.orEmpty()

        return when (queryType) {
            SceneQueryType.LEFT -> {
                val hits = ranked.filter { it.direction == Direction.LEFT || it.direction == Direction.SLIGHT_LEFT }
                if (hits.isEmpty()) "Nothing detected on your left."
                else hits.take(3).joinToString(". ") { it.spokenSummary }
            }
            SceneQueryType.RIGHT -> {
                val hits = ranked.filter { it.direction == Direction.RIGHT || it.direction == Direction.SLIGHT_RIGHT }
                if (hits.isEmpty()) "Nothing detected on your right."
                else hits.take(3).joinToString(". ") { it.spokenSummary }
            }
            SceneQueryType.MOVING -> {
                val hits = ranked.filter { it.moving || it.approaching }
                if (hits.isEmpty()) "Nothing appears to be moving nearby."
                else hits.take(2).joinToString(". ") { it.spokenSummary }
            }
            SceneQueryType.NEAREST -> {
                val top = ranked.firstOrNull()
                top?.spokenSummary ?: "Nothing detected ahead."
            }
            SceneQueryType.PATH_BLOCKED -> {
                when (result.hazardState) {
                    HazardState.DROP_CONFIRMED -> "Drop-off detected ahead. Stop and check with your cane."
                    HazardState.POSSIBLE_DROP -> "Possible step down ahead. Use caution."
                    HazardState.SCENE_NOT_TRAVERSABLE -> "Path appears blocked ahead."
                    else -> {
                        val inPath = ranked.filter { it.walkingPathRelevance }
                        if (inPath.isEmpty()) "No obstacles detected in your path. Still use your cane."
                        else "${inPath.first().spokenSummary} Use caution."
                    }
                }
            }
            SceneQueryType.COUNT_OR_CHECK -> {
                val rawTarget = subject?.trim()?.lowercase().orEmpty()
                val target = when (rawTarget) {
                    "chase", "tx", "share", "cheers", "care", "hair", "cher" -> "chair"
                    "cable", "label", "stable" -> "table"
                    "portal", "model", "bottom", "mortal" -> "bottle"
                    "version", "parson", "prison" -> "person"
                    "back", "bug", "big", "beg" -> "bag"
                    "tour", "more", "poor", "store" -> "door"
                    "cap", "cop" -> "cup"
                    "phone", "cone", "bone" -> "cell phone"
                    "laptop", "lab top" -> "laptop"
                    "classes" -> "glasses"
                    "kids", "kiss" -> "keys"
                    else -> rawTarget
                }
                if (target.isEmpty()) return SceneNarrator.describe(result, assessment)
                val matches = ranked.filter { it.label != null && (target in it.label || it.label in target) }
                when {
                    matches.isEmpty() -> "I don't see any $target ahead right now."
                    matches.size == 1 -> "Yes, ${matches.first().spokenSummary}"
                    else -> "I see ${matches.size} ${target}s. Closest: ${matches.first().spokenSummary}"
                }
            }
        }
    }
}
