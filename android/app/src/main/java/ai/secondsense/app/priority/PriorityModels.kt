package ai.secondsense.app.priority

import ai.secondsense.app.inference.DistanceCategory

/**
 * Four-tier dynamic priority categories for environmental awareness.
 */
enum class PriorityTier {
    IMMEDIATE_HAZARD,
    NAVIGATION,
    GENERAL_AWARENESS,
    OPTIONAL,
}

enum class Direction(val spokenPhrase: String) {
    LEFT("to your left"),
    SLIGHT_LEFT("slightly to your left"),
    AHEAD("ahead"),
    SLIGHT_RIGHT("slightly to your right"),
    RIGHT("to your right"),
}

enum class RecommendedOutput {
    INTERRUPT_SPEECH,
    SPOKEN_ALERT,
    PASSIVE_CUE,
    SILENT,
}

/**
 * Structured decision produced by [ObjectPriorityEngine] for each tracked/detected object.
 */
data class PrioritizedObject(
    val trackId: Int,
    val label: String?,
    val priority: PriorityTier,
    val direction: Direction,
    val distanceCategory: DistanceCategory,
    val confidence: Float,
    val depthConfidence: Float,
    val walkingPathRelevance: Boolean,
    val approaching: Boolean,
    val moving: Boolean,
    val framesSeen: Int,
    val reason: String,
    val recommendedOutput: RecommendedOutput,
    val spokenSummary: String,
)

/**
 * Deterministic spatial relationship between two detected objects.
 */
data class SceneRelationship(
    val subject: String,
    val relation: String,
    val anchor: String,
    val description: String,
)

data class PriorityAssessment(
    val topAlert: PrioritizedObject?,
    val ranked: List<PrioritizedObject>,
    val relationships: List<SceneRelationship>,
)
