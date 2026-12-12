package ai.secondsense.app.ar

import java.util.PriorityQueue
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Step 5 of the AR room-map pipeline: A* pathfinding over [OccupancyGrid].
 *
 * Treats [OccupancyGrid.State.BLOCKED] cells as impassable, [OccupancyGrid.State.FREE] as
 * low-cost, and [OccupancyGrid.State.UNKNOWN] as higher-cost with an explicit uncertainty
 * warning so the user is never told an unmapped route is guaranteed clear.
 */
object OccupancyRouter {

    data class RoutePlan(
        val reachable: Boolean,
        val waypointsWorldXZ: List<Pair<Float, Float>>,
        val totalMeters: Float,
        val crossedUnknown: Boolean,
        val spokenSummary: String,
    )

    private data class Node(
        val c: Int,
        val r: Int,
        val g: Float,
        val f: Float,
    )

    fun planRoute(
        grid: OccupancyGrid,
        startX: Float,
        startZ: Float,
        goalX: Float,
        goalZ: Float,
    ): RoutePlan {
        val sc = grid.colOf(startX).coerceIn(0, grid.cells - 1)
        val sr = grid.rowOf(startZ).coerceIn(0, grid.cells - 1)
        val gc = grid.colOf(goalX).coerceIn(0, grid.cells - 1)
        val gr = grid.rowOf(goalZ).coerceIn(0, grid.cells - 1)

        if (grid.stateAt(gc, gr) == OccupancyGrid.State.BLOCKED) {
            return RoutePlan(
                reachable = false,
                waypointsWorldXZ = emptyList(),
                totalMeters = 0f,
                crossedUnknown = false,
                spokenSummary = "Destination cell appears blocked on the saved room map.",
            )
        }

        val total = grid.cells * grid.cells
        val gScore = FloatArray(total) { Float.POSITIVE_INFINITY }
        val parent = IntArray(total) { -1 }
        val closed = BooleanArray(total)

        fun idx(c: Int, r: Int) = r * grid.cells + c
        fun h(c: Int, r: Int) = hypot((gc - c).toDouble(), (gr - r).toDouble()).toFloat()

        val startIdx = idx(sc, sr)
        gScore[startIdx] = 0f
        val pq = PriorityQueue<Node>(compareBy { it.f })
        pq.add(Node(sc, sr, 0f, h(sc, sr)))

        val dirs = arrayOf(
            1 to 0, -1 to 0, 0 to 1, 0 to -1,
            1 to 1, 1 to -1, -1 to 1, -1 to -1,
        )

        var found = false
        while (pq.isNotEmpty()) {
            val cur = pq.poll()!!
            val ci = idx(cur.c, cur.r)
            if (closed[ci]) continue
            closed[ci] = true
            if (cur.c == gc && cur.r == gr) { found = true; break }

            for ((dc, dr) in dirs) {
                val nc = cur.c + dc
                val nr = cur.r + dr
                if (nc !in 0 until grid.cells || nr !in 0 until grid.cells) continue
                val state = grid.stateAt(nc, nr)
                if (state == OccupancyGrid.State.BLOCKED) continue

                val stepDist = if (dc != 0 && dr != 0) 1.414f else 1f
                val penalty = if (state == OccupancyGrid.State.UNKNOWN) 2.5f else 1f
                val ng = cur.g + stepDist * penalty
                val ni = idx(nc, nr)
                if (ng < gScore[ni]) {
                    gScore[ni] = ng
                    parent[ni] = ci
                    pq.add(Node(nc, nr, ng, ng + h(nc, nr)))
                }
            }
        }

        if (!found) {
            return RoutePlan(
                reachable = false,
                waypointsWorldXZ = emptyList(),
                totalMeters = 0f,
                crossedUnknown = true,
                spokenSummary = "No clear path found on the saved room map. Use your cane and scan again.",
            )
        }

        val half = grid.cells / 2
        val path = ArrayList<Pair<Float, Float>>()
        var crossedUnknown = false
        var cur = idx(gc, gr)
        while (cur != -1) {
            val c = cur % grid.cells
            val r = cur / grid.cells
            if (grid.stateAt(c, r) == OccupancyGrid.State.UNKNOWN) crossedUnknown = true
            val wx = (c - half) * grid.cellM
            val wz = (r - half) * grid.cellM
            path += wx to wz
            cur = parent[cur]
        }
        path.reverse()

        var meters = 0f
        for (i in 1 until path.size) {
            meters += hypot(
                (path[i].first - path[i - 1].first).toDouble(),
                (path[i].second - path[i - 1].second).toDouble(),
            ).toFloat()
        }

        val nextWp = path.getOrNull(1) ?: path.first()
        val angleDeg = Math.toDegrees(atan2((nextWp.first - startX).toDouble(), (-(nextWp.second - startZ)).toDouble())).toFloat()
        val dirWord = when {
            abs(angleDeg) < 25f -> "straight ahead"
            angleDeg in 25f..135f -> "to your right"
            angleDeg in -135f..-25f -> "to your left"
            else -> "behind you"
        }
        val caveat = if (crossedUnknown) " Map has unmapped areas; verify with your cane." else ""
        return RoutePlan(
            reachable = true,
            waypointsWorldXZ = path,
            totalMeters = meters,
            crossedUnknown = crossedUnknown,
            spokenSummary = "Route starts $dirWord, about ${"%.1f".format(meters)} metres total.$caveat",
        )
    }
}
