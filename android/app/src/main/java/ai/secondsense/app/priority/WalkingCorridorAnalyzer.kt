package ai.secondsense.app.priority

import ai.secondsense.app.inference.BBox
import ai.secondsense.app.inference.decode.TraversableCorridor

/**
 * Evaluates whether a detected bounding box intersects the IMU-stabilized walking corridor
 * and maps its horizontal position to a human-friendly [Direction].
 */
object WalkingCorridorAnalyzer {

    data class CorridorResult(
        val inWalkingCorridor: Boolean,
        val overlapFraction: Float,
        val direction: Direction,
    )

    fun evaluate(
        box: BBox,
        pitchDeg: Float = 0f,
        rollDeg: Float = 0f,
    ): CorridorResult {
        val corridor = TraversableCorridor.from(pitchDeg, rollDeg)
        val ix1 = maxOf(box.left, corridor.x1)
        val iy1 = maxOf(box.top, corridor.y1)
        val ix2 = minOf(box.right, corridor.x2)
        val iy2 = minOf(box.bottom, corridor.y2)
        val interArea = (ix2 - ix1).coerceAtLeast(0f) * (iy2 - iy1).coerceAtLeast(0f)
        val boxArea = box.area.coerceAtLeast(1e-5f)
        val overlap = (interArea / boxArea).coerceIn(0f, 1f)

        // Also treat objects straddling the central walking band (0.30..0.70) as path-relevant
        // when their bottom edge reaches into the lower half of the frame.
        val centralXOverlap = box.right >= 0.32f && box.left <= 0.68f && box.bottom >= 0.42f
        val inCorridor = overlap >= 0.20f || centralXOverlap

        val cx = box.centerX
        val direction = when {
            cx < 0.25f -> Direction.LEFT
            cx < 0.42f -> Direction.SLIGHT_LEFT
            cx <= 0.58f -> Direction.AHEAD
            cx <= 0.75f -> Direction.SLIGHT_RIGHT
            else -> Direction.RIGHT
        }

        return CorridorResult(
            inWalkingCorridor = inCorridor,
            overlapFraction = overlap,
            direction = direction,
        )
    }
}
