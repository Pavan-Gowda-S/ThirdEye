package ai.secondsense.app.inference.decode

import ai.secondsense.app.inference.BBox
import ai.secondsense.app.inference.Detection
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Fills in the COARSE motion signals the pipeline expects — [Detection.moving] (#15's
 * static/dynamic split) and [Detection.approaching] (rate-of-approach, #13) — by matching
 * each detection to the previous frame's detection of the same class.
 *
 * DELIBERATELY COARSE (Bible §11/§13.2): this is a "is this box moving" flag and a signed
 * proximity delta, NOT velocity tracking and NOT Time-to-Collision. Full frame-to-frame
 * TTC physics is a rejected stretch goal. One frame of memory, nearest-center matching
 * within a gate — cheap, and enough to let a walking person outrank a parked chair.
 *
 * Stateful: one instance per engine. Runtime-agnostic — the QNN engine reuses it as-is.
 */
class MotionTracker(
    /** center-distance gate (normalized) for matching a det to last frame's. */
    private val matchGate: Float = 0.12f,
    /** center shift above this (normalized/frame) counts as "moving". */
    private val movingThreshold: Float = 0.02f,
    /** scale factor turning a proximity delta into the reported approaching value. */
    private val approachGain: Float = 4f,
    /**
     * Research candidate (secondsense_research_candidates_v1.md §3, item 5) — scale factor
     * turning ego-motion-COMPENSATED 2D shift into an urgency BOOST added on top of the
     * depth-based approaching value. WHY: a single 2D box-centroid flow vector can't tell us
     * the SIGN of depth change on its own (lateral motion looks the same as no motion in a
     * flat projection) — only depth-delta can say "getting closer" vs "getting farther".
     * What flow magnitude CAN add: fast independent motion near you (a cyclist crossing your
     * path, unpredictable) is itself hazard-relevant even before the depth signal catches up
     * (depth updates only every Nth frame — see depthEveryN in TfliteInferenceEngine — so it
     * lags a fast-moving object more than a slow proximity change). This is deliberately only
     * ever additive on an already-nonnegative depth signal (see [annotate]) — it boosts
     * urgency, it never flips "receding" into "approaching".
     */
    private val flowApproachGain: Float = 3f,
    /** Minimum IoU or center-gate match across frames; tracks survive brief dropouts. */
    private val maxMissedFrames: Int = 3,
    private val minIouMatch: Float = 0.15f,
) {
    private data class Track(
        val id: Int,
        val label: String?,
        val box: BBox,
        val cx: Float,
        val cy: Float,
        val proximity: Float,
        val framesSeen: Int,
        val missed: Int = 0,
    )

    private var nextId = 1
    private var tracks: List<Track> = emptyList()

    /**
     * Return copies of [dets] with `trackId`, `framesSeen`, `moving`, and `approaching`
     * filled from multi-frame tracking. Call once per frame, in order.
     */
    fun annotate(dets: List<Detection>, egoMotion: Pair<Float, Float> = 0f to 0f): List<Detection> {
        val (egoDx, egoDy) = egoMotion
        val matchedTrackIds = HashSet<Int>()
        val nextTracks = ArrayList<Track>(dets.size + tracks.size)

        val out = dets.map { d ->
            val match = bestTrackMatch(d.label, d.box, matchedTrackIds)
            if (match == null) {
                val id = nextId++
                nextTracks += Track(
                    id = id,
                    label = d.label,
                    box = d.box,
                    cx = d.box.centerX,
                    cy = d.box.centerY,
                    proximity = d.proximity,
                    framesSeen = 1,
                )
                d.copy(moving = false, approaching = 0f, trackId = id, framesSeen = 1)
            } else {
                matchedTrackIds += match.id
                val rawDx = d.box.centerX - match.cx
                val rawDy = d.box.centerY - match.cy
                // ego-motion-compensated shift: what's left after subtracting camera motion.
                val shift = hypot((rawDx - egoDx).toDouble(), (rawDy - egoDy).toDouble()).toFloat()
                val moving = shift > movingThreshold
                val depthApproaching = ((d.proximity - match.proximity) * approachGain).coerceIn(-1f, 1f)
                val approaching = if (depthApproaching >= 0f) {
                    (depthApproaching + shift * flowApproachGain).coerceIn(-1f, 1f)
                } else {
                    depthApproaching
                }
                val seen = match.framesSeen + 1
                nextTracks += Track(
                    id = match.id,
                    label = d.label,
                    box = d.box,
                    cx = d.box.centerX,
                    cy = d.box.centerY,
                    proximity = d.proximity,
                    framesSeen = seen,
                )
                d.copy(
                    moving = moving,
                    approaching = approaching,
                    trackId = match.id,
                    framesSeen = seen,
                )
            }
        }

        // Keep unmatched tracks alive briefly so 1-3 frame detection flickers keep their ID.
        for (t in tracks) {
            if (t.id !in matchedTrackIds && t.missed < maxMissedFrames) {
                nextTracks += t.copy(missed = t.missed + 1)
            }
        }
        tracks = nextTracks
        return out
    }

    /** Reset on target loss / mode change so stale motion doesn't leak across a gap. */
    fun reset() {
        tracks = emptyList()
    }

    private fun bestTrackMatch(label: String?, box: BBox, usedIds: Set<Int>): Track? {
        var best: Track? = null
        var bestScore = Float.NEGATIVE_INFINITY
        for (t in tracks) {
            if (t.id in usedIds || t.label != label) continue
            val iou = boxIou(box, t.box)
            val dist = hypot((box.centerX - t.cx).toDouble(), (box.centerY - t.cy).toDouble()).toFloat()
            if (iou < minIouMatch && dist >= matchGate) continue
            val score = iou * 2f - dist
            if (score > bestScore) {
                bestScore = score
                best = t
            }
        }
        return best
    }

    private fun boxIou(a: BBox, b: BBox): Float {
        val ix1 = maxOf(a.left, b.left)
        val iy1 = maxOf(a.top, b.top)
        val ix2 = minOf(a.right, b.right)
        val iy2 = minOf(a.bottom, b.bottom)
        val inter = (ix2 - ix1).coerceAtLeast(0f) * (iy2 - iy1).coerceAtLeast(0f)
        if (inter <= 0f) return 0f
        val union = a.area + b.area - inter
        return if (union > 0f) inter / union else 0f
    }
}
