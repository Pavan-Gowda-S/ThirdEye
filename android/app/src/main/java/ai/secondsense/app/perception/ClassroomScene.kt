package ai.secondsense.app.perception

/**
 * Phase 5 — classroom summary from the COCO detector's labels (seats, desks, screen).
 * COCO has no door, podium or stairs class, so those are NOT detected here.
 */
object ClassroomScene {
    private val SEATS = setOf("chair", "bench")
    private val DESKS = setOf("dining table", "desk", "table")
    private val SCREENS = setOf("tv", "tvmonitor", "television", "monitor")

    /** Returns a spoken sentence if the labels look like a classroom, else null. */
    fun describe(labels: List<String>): String? {
        val seats = labels.count { it in SEATS }
        val desks = labels.count { it in DESKS }
        val screen = labels.any { it in SCREENS }
        val looksLikeClassroom = (seats >= 3 && desks >= 1) || seats >= 4
        if (!looksLikeClassroom) return null
        val parts = mutableListOf("about $seats seats")
        if (desks > 0) parts += if (desks == 1) "1 desk" else "$desks desks"
        if (screen) parts += "a screen"
        return "Looks like a classroom: ${parts.joinToString(", ")}."
    }
}
