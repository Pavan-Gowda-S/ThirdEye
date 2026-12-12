package ai.secondsense.app.priority

import ai.secondsense.app.context.AppContext
import ai.secondsense.app.inference.ConfidenceTier
import ai.secondsense.app.inference.Detection
import ai.secondsense.app.inference.DistanceCategory
import ai.secondsense.app.inference.FrameResult
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Context-aware Object Intelligence & Dynamic Priority Engine.
 *
 * Separates perception ([FrameResult]) from spoken/navigation prioritization:
 * assigns dynamic P1..P4 tiers based on walking-corridor relevance, distance category,
 * approach velocity, detection stability ([Detection.framesSeen]), and [AppContext].
 */
class ObjectPriorityEngine {

    fun assess(
        result: FrameResult,
        context: AppContext = AppContext.WALKING,
        pitchDeg: Float = 0f,
        rollDeg: Float = 0f,
    ): PriorityAssessment {
        val ranked = result.detections.map { det ->
            scoreDetection(det, result.depthAvailable, result.depthConfidence, context, pitchDeg, rollDeg)
        }.sortedWith(
            compareBy<PrioritizedObject> { it.priority.ordinal }
                .thenByDescending { it.walkingPathRelevance }
                .thenByDescending { it.approaching }
                .thenByDescending { distanceRank(it.distanceCategory) }
                .thenByDescending { it.confidence }
        )

        val relationships = deriveRelationships(result.detections)
        val topAlert = ranked.firstOrNull {
            it.recommendedOutput == RecommendedOutput.INTERRUPT_SPEECH ||
                it.recommendedOutput == RecommendedOutput.SPOKEN_ALERT
        }

        return PriorityAssessment(
            topAlert = topAlert,
            ranked = ranked,
            relationships = relationships,
        )
    }

    private fun scoreDetection(
        det: Detection,
        depthAvailable: Boolean,
        frameDepthConf: Float,
        context: AppContext,
        pitchDeg: Float,
        rollDeg: Float,
    ): PrioritizedObject {
        val corridor = WalkingCorridorAnalyzer.evaluate(det.box, pitchDeg, rollDeg)
        val effDepthConf = if (det.depthConfidence > 0f) det.depthConfidence else frameDepthConf
        val distCat = if (det.distanceCategory != DistanceCategory.UNKNOWN) {
            det.distanceCategory
        } else {
            DistanceCategory.from(det.proximity, depthAvailable, effDepthConf)
        }
        val isApproaching = det.approaching >= 0.20f
        val isRapidApproach = det.approaching >= 0.35f
        val isStable = det.framesSeen >= 2 || det.score >= 0.65f || det.tier == ConfidenceTier.RED
        val isNavClass = det.label != null && det.label in NAVIGATION_CLASSES

        val (priority, reason) = when {
            // P1: Immediate potential hazards
            corridor.inWalkingCorridor && distCat == DistanceCategory.VERY_CLOSE && isStable ->
                PriorityTier.IMMEDIATE_HAZARD to "Very close obstacle in walking corridor"

            corridor.inWalkingCorridor && isRapidApproach && distCat in listOf(DistanceCategory.VERY_CLOSE, DistanceCategory.NEAR) ->
                PriorityTier.IMMEDIATE_HAZARD to "Rapidly approaching obstacle in walking path"

            det.tier == ConfidenceTier.RED && corridor.inWalkingCorridor && det.proximity >= 0.78f ->
                PriorityTier.IMMEDIATE_HAZARD to "Unidentified close obstacle in walking path"

            // P2: Important navigation information
            corridor.inWalkingCorridor && distCat in listOf(DistanceCategory.NEAR, DistanceCategory.MODERATE) && isStable ->
                PriorityTier.NAVIGATION to "Obstacle overlaps estimated walking corridor"

            isNavClass && distCat in listOf(DistanceCategory.VERY_CLOSE, DistanceCategory.NEAR) ->
                PriorityTier.NAVIGATION to "Navigation-relevant object nearby"

            isApproaching && distCat != DistanceCategory.FAR ->
                PriorityTier.NAVIGATION to "Moving object approaching nearby"

            // P3: General environmental awareness
            isStable && (det.score >= 0.40f || distCat == DistanceCategory.NEAR) ->
                PriorityTier.GENERAL_AWARENESS to "General surrounding object"

            // P4: Optional / low-confidence background
            else ->
                PriorityTier.OPTIONAL to "Background or low-confidence detection"
        }

        val recommended = recommendOutput(priority, context, isStable)
        val spoken = formatSpokenSummary(det.label, priority, corridor.direction, distCat, isApproaching)

        return PrioritizedObject(
            trackId = det.trackId,
            label = det.label,
            priority = priority,
            direction = corridor.direction,
            distanceCategory = distCat,
            confidence = det.score,
            depthConfidence = effDepthConf,
            walkingPathRelevance = corridor.inWalkingCorridor,
            approaching = isApproaching,
            moving = det.moving,
            framesSeen = det.framesSeen,
            reason = reason,
            recommendedOutput = recommended,
            spokenSummary = spoken,
        )
    }

    private fun recommendOutput(
        priority: PriorityTier,
        context: AppContext,
        isStable: Boolean,
    ): RecommendedOutput = when (priority) {
        PriorityTier.IMMEDIATE_HAZARD -> RecommendedOutput.INTERRUPT_SPEECH
        PriorityTier.NAVIGATION -> when (context) {
            AppContext.WALKING, AppContext.STANDING, AppContext.HOME ->
                if (isStable) RecommendedOutput.SPOKEN_ALERT else RecommendedOutput.PASSIVE_CUE
            AppContext.SITTING, AppContext.TRANSIT, AppContext.CONVERSATION ->
                RecommendedOutput.PASSIVE_CUE
        }
        PriorityTier.GENERAL_AWARENESS -> when (context) {
            AppContext.HOME, AppContext.STANDING -> RecommendedOutput.PASSIVE_CUE
            else -> RecommendedOutput.SILENT
        }
        PriorityTier.OPTIONAL -> RecommendedOutput.SILENT
    }

    private fun formatSpokenSummary(
        label: String?,
        priority: PriorityTier,
        direction: Direction,
        distance: DistanceCategory,
        approaching: Boolean,
    ): String {
        val name = label ?: "obstacle"
        val distWord = when (distance) {
            DistanceCategory.VERY_CLOSE -> "very close"
            DistanceCategory.NEAR -> "near"
            DistanceCategory.MODERATE -> "a few steps away"
            DistanceCategory.FAR -> "far"
            DistanceCategory.UNKNOWN -> "at uncertain distance"
        }
        return when {
            priority == PriorityTier.IMMEDIATE_HAZARD && approaching ->
                "Caution. $name approaching ${direction.spokenPhrase}, $distWord."
            priority == PriorityTier.IMMEDIATE_HAZARD ->
                "Stop. $name $distWord ${direction.spokenPhrase}."
            approaching ->
                "$name approaching ${direction.spokenPhrase}, $distWord."
            else ->
                "$name ${direction.spokenPhrase}, $distWord."
        }
    }

    /**
     * Lightweight deterministic scene relationships between pairs of named objects.
     */
    fun deriveRelationships(detections: List<Detection>): List<SceneRelationship> {
        val named = detections.filter { !it.label.isNullOrBlank() && it.score >= 0.35f }
        if (named.size < 2) return emptyList()
        val out = ArrayList<SceneRelationship>()
        val seenPairs = HashSet<String>()

        for (i in named.indices) {
            for (j in i + 1 until named.size) {
                val a = named[i]; val b = named[j]
                val la = a.label!!; val lb = b.label!!
                if (la == lb) continue
                val dist2d = hypot((a.box.centerX - b.box.centerX).toDouble(), (a.box.centerY - b.box.centerY).toDouble()).toFloat()
                val proxDiff = abs(a.proximity - b.proximity)
                if (dist2d > 0.28f || proxDiff > 0.25f) continue

                val rel = matchRelation(la, lb) ?: continue
                val key = "${rel.subject}|${rel.relation}|${rel.anchor}"
                if (seenPairs.add(key)) out += rel
                if (out.size >= 3) return out
            }
        }
        return out
    }

    private fun matchRelation(a: String, b: String): SceneRelationship? {
        val pair = setOf(a, b)
        return when {
            "chair" in pair && ("table" in pair || "dining table" in pair || "desk" in pair) -> {
                val anchor = if ("dining table" in pair) "dining table" else if ("desk" in pair) "desk" else "table"
                SceneRelationship("chair", "beside", anchor, "a chair beside a $anchor")
            }
            "person" in pair && ("car" in pair || "bus" in pair || "motorcycle" in pair || "bicycle" in pair) -> {
                val veh = pair.first { it != "person" }
                SceneRelationship("person", "near", veh, "a person near a $veh")
            }
            ("backpack" in pair || "handbag" in pair || "suitcase" in pair) &&
                ("chair" in pair || "desk" in pair || "bed" in pair || "couch" in pair) -> {
                val bag = pair.first { it in setOf("backpack", "handbag", "suitcase") }
                val furn = pair.first { it != bag }
                SceneRelationship(bag, "near", furn, "$bag near $furn")
            }
            ("bottle" in pair || "cup" in pair) && ("table" in pair || "dining table" in pair || "desk" in pair) -> {
                val item = pair.first { it in setOf("bottle", "cup") }
                val surf = pair.first { it != item }
                SceneRelationship(item, "on or near", surf, "$item near $surf")
            }
            else -> null
        }
    }

    private fun distanceRank(d: DistanceCategory): Int = when (d) {
        DistanceCategory.VERY_CLOSE -> 4
        DistanceCategory.NEAR -> 3
        DistanceCategory.MODERATE -> 2
        DistanceCategory.FAR -> 1
        DistanceCategory.UNKNOWN -> 0
    }

    companion object {
        private val NAVIGATION_CLASSES = setOf(
            "person", "bicycle", "car", "motorcycle", "bus", "truck",
            "chair", "couch", "bed", "dining table", "bench",
            "door", "stairs", "pole", "curb",
        )
    }
}
