package ai.secondsense.app.priority

import ai.secondsense.app.inference.DistanceCategory

/**
 * Prevents spoken announcement overload across frames.
 *
 * Tracks each object by persistent [PrioritizedObject.trackId] (or label+direction fallback
 * when untracked) and suppresses repeated announcements unless:
 *  - Its cooldown window has elapsed, OR
 *  - Its [PriorityTier] escalated (e.g. GENERAL_AWARENESS -> IMMEDIATE_HAZARD), OR
 *  - Its [DistanceCategory] moved closer (e.g. MODERATE -> NEAR / VERY_CLOSE).
 */
class AnnouncementSuppressor(
    private val p1CooldownMs: Long = 3_000L,
    private val p2CooldownMs: Long = 8_000L,
    private val p3CooldownMs: Long = 15_000L,
    private val globalMinIntervalMs: Long = 1_800L,
) {
    private data class Record(
        val priority: PriorityTier,
        val distance: DistanceCategory,
        val announcedAtMs: Long,
    )

    private val history = HashMap<String, Record>()
    private var lastGlobalAtMs = 0L

    fun selectForSpeech(
        assessment: PriorityAssessment,
        nowMs: Long,
    ): PrioritizedObject? {
        val candidate = assessment.topAlert ?: return null
        val isInterrupt = candidate.recommendedOutput == RecommendedOutput.INTERRUPT_SPEECH

        // Allow P1 urgent hazards to interrupt even within globalMinIntervalMs,
        // unless the exact same track was just announced within p1CooldownMs.
        if (!isInterrupt && lastGlobalAtMs > 0L && nowMs - lastGlobalAtMs < globalMinIntervalMs) {
            return null
        }

        val key = trackKey(candidate)
        val prev = history[key]
        if (prev != null) {
            val cooldown = when (candidate.priority) {
                PriorityTier.IMMEDIATE_HAZARD -> p1CooldownMs
                PriorityTier.NAVIGATION -> p2CooldownMs
                PriorityTier.GENERAL_AWARENESS -> p3CooldownMs
                PriorityTier.OPTIONAL -> Long.MAX_VALUE
            }
            val escalatedPriority = candidate.priority.ordinal < prev.priority.ordinal
            val gotCloser = distanceUrgency(candidate.distanceCategory) > distanceUrgency(prev.distance)
            val cooldownElapsed = (nowMs - prev.announcedAtMs) >= cooldown

            if (!escalatedPriority && !gotCloser && !cooldownElapsed) {
                return null
            }
        }

        history[key] = Record(
            priority = candidate.priority,
            distance = candidate.distanceCategory,
            announcedAtMs = nowMs,
        )
        lastGlobalAtMs = nowMs
        pruneStale(nowMs)
        return candidate
    }

    fun reset() {
        history.clear()
        lastGlobalAtMs = 0L
    }

    private fun trackKey(obj: PrioritizedObject): String =
        if (obj.trackId > 0) "t:${obj.trackId}"
        else "l:${obj.label ?: "unk"}:${obj.direction.name}"

    private fun distanceUrgency(d: DistanceCategory): Int = when (d) {
        DistanceCategory.VERY_CLOSE -> 4
        DistanceCategory.NEAR -> 3
        DistanceCategory.MODERATE -> 2
        DistanceCategory.FAR -> 1
        DistanceCategory.UNKNOWN -> 0
    }

    private fun pruneStale(nowMs: Long) {
        if (history.size <= 64) return
        val iter = history.entries.iterator()
        while (iter.hasNext()) {
            if (nowMs - iter.next().value.announcedAtMs > 60_000L) iter.remove()
        }
    }
}
