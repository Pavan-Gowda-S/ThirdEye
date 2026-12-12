package ai.secondsense.app.memory

import ai.secondsense.app.inference.DistanceCategory
import java.io.File

/**
 * Persistent local spatial & personal-object memory (`filesDir/memory/spatial_memory.json`).
 *
 * SAFETY & HONESTY INVARIANT:
 *  - Distinguishes currently-observed RAM sightings ([ObjectMemory]) from persisted historical
 *    sightings stored here.
 *  - Movable objects (keys, bag, phone, wallet, bottle, etc.) are explicitly flagged so recall
 *    always communicates age and that the item may have been moved.
 */
class SpatialMemoryStore(
    private val storageFile: File? = null,
) {
    data class PersistedObject(
        val label: String,
        val roomName: String?,
        val directionPhrase: String,
        val distanceCategory: DistanceCategory,
        val lastSeenMs: Long,
        val confidence: Float,
        val movable: Boolean,
    )

    data class PersistedRoom(
        val name: String,
        val landmarks: List<String>,
        val updatedAtMs: Long,
    )

    private val objects = LinkedHashMap<String, PersistedObject>()
    private val rooms = LinkedHashMap<String, PersistedRoom>()

    init {
        loadFromDisk()
    }

    @Synchronized
    fun recordObject(
        label: String,
        roomName: String?,
        directionPhrase: String,
        distanceCategory: DistanceCategory,
        confidence: Float,
        nowMs: Long,
    ) {
        val key = label.trim().lowercase()
        if (key.isEmpty()) return
        objects[key] = PersistedObject(
            label = key,
            roomName = roomName?.trim()?.lowercase()?.ifEmpty { null },
            directionPhrase = directionPhrase,
            distanceCategory = distanceCategory,
            lastSeenMs = nowMs,
            confidence = confidence.coerceIn(0f, 1f),
            movable = key in MOVABLE_ITEMS,
        )
        saveToDisk()
    }

    @Synchronized
    fun recallObject(label: String): PersistedObject? {
        val key = label.trim().lowercase()
        if (key.isEmpty()) return null
        return objects[key]
            ?: objects.entries.firstOrNull { key in it.key || it.key in key }?.value
    }

    @Synchronized
    fun recallPersistedPhrase(label: String, nowMs: Long): String? {
        val obj = recallObject(label) ?: return null
        val ageStr = formatAge(nowMs - obj.lastSeenMs)
        val roomPart = obj.roomName?.let { " in $it" }.orEmpty()
        val distPart = when (obj.distanceCategory) {
            DistanceCategory.VERY_CLOSE -> "very close"
            DistanceCategory.NEAR -> "near"
            DistanceCategory.MODERATE -> "a few steps away"
            DistanceCategory.FAR -> "across the room"
            DistanceCategory.UNKNOWN -> "at uncertain distance"
        }
        val caveat = if (obj.movable) " Since it can be moved, it may no longer be there." else ""
        return "Your ${obj.label} was last seen $ageStr$roomPart, $distPart ${obj.directionPhrase}.$caveat"
    }

    @Synchronized
    fun rememberRoom(name: String, landmarks: List<String>, nowMs: Long): PersistedRoom {
        val key = name.trim().lowercase().ifEmpty { "this room" }
        val cleanLandmarks = landmarks.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct().take(8)
        val room = PersistedRoom(key, cleanLandmarks, nowMs)
        rooms[key] = room
        saveToDisk()
        return room
    }

    @Synchronized
    fun forgetRoom(name: String): Boolean {
        val key = name.trim().lowercase()
        val removed = rooms.remove(key) != null
        if (removed) saveToDisk()
        return removed
    }

    @Synchronized
    fun getRoom(name: String): PersistedRoom? {
        val key = name.trim().lowercase()
        return rooms[key] ?: rooms.entries.firstOrNull { key in it.key || it.key in key }?.value
    }

    @Synchronized
    fun roomCount(): Int = rooms.size

    private fun formatAge(ageMs: Long): String {
        val s = (ageMs / 1000L).coerceAtLeast(0L)
        return when {
            s < 60 -> "just now"
            s < 3600 -> "${s / 60} minutes ago"
            s < 86_400 -> "${s / 3600} hours ago"
            else -> "${s / 86_400} days ago"
        }
    }

    private fun saveToDisk() {
        val f = storageFile ?: return
        runCatching {
            f.parentFile?.mkdirs()
            val sb = StringBuilder()
            for (o in objects.values) {
                sb.append("O\t")
                    .append(o.label).append('\t')
                    .append(o.roomName.orEmpty()).append('\t')
                    .append(o.directionPhrase).append('\t')
                    .append(o.distanceCategory.name).append('\t')
                    .append(o.lastSeenMs).append('\t')
                    .append(o.confidence).append('\t')
                    .append(o.movable).append('\n')
            }
            for (r in rooms.values) {
                sb.append("R\t")
                    .append(r.name).append('\t')
                    .append(r.updatedAtMs).append('\t')
                    .append(r.landmarks.joinToString(",")).append('\n')
            }
            f.writeText(sb.toString())
        }
    }

    private fun loadFromDisk() {
        val f = storageFile ?: return
        if (!f.exists()) return
        runCatching {
            for (line in f.readLines()) {
                if (line.isBlank()) continue
                val parts = line.split('\t')
                when (parts.firstOrNull()) {
                    "O" -> if (parts.size >= 8) {
                        val label = parts[1]
                        objects[label] = PersistedObject(
                            label = label,
                            roomName = parts[2].ifBlank { null },
                            directionPhrase = parts[3],
                            distanceCategory = runCatching { DistanceCategory.valueOf(parts[4]) }
                                .getOrDefault(DistanceCategory.UNKNOWN),
                            lastSeenMs = parts[5].toLongOrNull() ?: 0L,
                            confidence = parts[6].toFloatOrNull() ?: 0.5f,
                            movable = parts[7].toBooleanStrictOrNull() ?: true,
                        )
                    }
                    "R" -> if (parts.size >= 4) {
                        val name = parts[1]
                        val ts = parts[2].toLongOrNull() ?: 0L
                        val lms = parts[3].split(',').map { it.trim() }.filter { it.isNotEmpty() }
                        rooms[name] = PersistedRoom(name, lms, ts)
                    }
                }
            }
        }
    }

    companion object {
        private val MOVABLE_ITEMS = setOf(
            "keys", "key", "wallet", "backpack", "handbag", "suitcase", "bag",
            "bottle", "cup", "cell phone", "phone", "remote", "book", "laptop", "shoes",
        )
    }
}
