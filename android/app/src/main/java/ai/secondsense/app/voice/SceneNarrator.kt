package ai.secondsense.app.voice

import ai.secondsense.app.inference.DistanceCategory
import ai.secondsense.app.inference.FrameResult
import ai.secondsense.app.inference.decode.HazardState
import ai.secondsense.app.priority.PriorityAssessment

/**
 * "What's around me?" — double-tap scene description.
 *
 * Closes the describe-the-scene gap with Seeing AI / Google Lookout, but fully OFFLINE and
 * instant, with NO language model. Uses [PriorityAssessment] when available to order objects
 * by navigation relevance and include deterministic scene relationships.
 */
object SceneNarrator {

    fun describe(result: FrameResult?, assessment: PriorityAssessment? = null): String {
        if (result == null) return "Scene not ready"
        val parts = ArrayList<String>()

        when (result.hazardState) {
            HazardState.DROP_CONFIRMED -> parts += "drop-off ahead"
            HazardState.POSSIBLE_DROP -> parts += "possible drop-off ahead"
            HazardState.SCENE_NOT_TRAVERSABLE -> parts += "path blocked ahead"
            else -> {}
        }

        if (assessment != null && assessment.ranked.isNotEmpty()) {
            val top = assessment.ranked
                .filter { !it.label.isNullOrBlank() }
                .take(3)
            for (o in top) {
                val dist = when (o.distanceCategory) {
                    DistanceCategory.VERY_CLOSE -> "very close"
                    DistanceCategory.NEAR -> "close"
                    DistanceCategory.MODERATE -> "a few steps away"
                    DistanceCategory.FAR -> "far"
                    DistanceCategory.UNKNOWN -> "at uncertain distance"
                }
                parts += "${o.label} $dist ${o.direction.spokenPhrase}"
            }
            assessment.relationships.firstOrNull()?.let { rel ->
                parts += rel.description
            }
            return if (parts.isEmpty()) "Nothing detected ahead" else parts.joinToString(", ")
        }

        val named = result.detections
            .filter { !it.label.isNullOrBlank() }
            .sortedByDescending { it.proximity }
            .take(3)

        for (d in named) {
            val dist = when {
                !result.depthAvailable -> "at uncertain distance"
                d.proximity >= 0.7f -> "very close"
                d.proximity >= 0.45f -> "close"
                d.proximity >= 0.25f -> "a few steps away"
                else -> "far"
            }
            val dir = when {
                d.box.centerX < 0.4f -> "to your left"
                d.box.centerX > 0.6f -> "to your right"
                else -> "straight ahead"
            }
            parts += "${d.label} $dist $dir"
        }

        return if (parts.isEmpty()) "Nothing detected ahead" else parts.joinToString(", ")
    }
}
