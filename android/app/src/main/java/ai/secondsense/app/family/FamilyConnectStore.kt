package ai.secondsense.app.family

import java.io.File

/**
 * Optional, local-first Family Connect store (`filesDir/family/family_connect.json`).
 *
 * PRIVACY INVARIANT:
 *  - Completely separate from the core offline accessibility engine.
 *  - No background location tracking or silent alerts; Safe Arrival check-ins only
 *    prompt the user locally when due and require explicit user action to contact anyone.
 */
class FamilyConnectStore(
    private val storageFile: File? = null,
) {
    data class TrustedContact(
        val name: String,
        val relationship: String,
        val phoneNumber: String,
        val isEmergency: Boolean = false,
    )

    data class SafeArrivalTrip(
        val destination: String,
        val startedAtMs: Long,
        val expectedMinutes: Int,
        val active: Boolean = true,
    )

    data class FamilyNote(
        val fromName: String,
        val text: String,
        val createdAtMs: Long,
        val heard: Boolean = false,
    )

    private val contacts = LinkedHashMap<String, TrustedContact>()
    private val notes = ArrayList<FamilyNote>()
    private var activeTrip: SafeArrivalTrip? = null

    init {
        load()
    }

    @Synchronized
    fun saveContact(name: String, relationship: String, phoneNumber: String, isEmergency: Boolean = false) {
        val cleanName = name.trim()
        val cleanRel = relationship.trim().lowercase()
        val cleanNum = phoneNumber.replace(Regex("[^+0-9]"), "")
        if (cleanName.isEmpty() || cleanNum.isEmpty()) return
        val key = cleanRel.ifEmpty { cleanName.lowercase() }
        contacts[key] = TrustedContact(cleanName, cleanRel, cleanNum, isEmergency)
        save()
    }

    @Synchronized
    fun findContact(query: String): TrustedContact? {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return null
        return contacts[q] ?: contacts.values.firstOrNull {
            it.name.lowercase() == q || it.relationship == q || q in it.name.lowercase() || q in it.relationship
        }
    }

    @Synchronized
    fun emergencyContact(): TrustedContact? =
        contacts.values.firstOrNull { it.isEmergency } ?: contacts.values.firstOrNull()

    /**
     * Seed default trusted contacts only if the store has no contacts yet.
     * Safe to call on every app launch without overwriting user edits.
     */
    @Synchronized
    fun ensureDefaultContactsIfEmpty(defaults: List<TrustedContact>) {
        if (contacts.isNotEmpty()) return
        for (c in defaults) {
            saveContact(c.name, c.relationship, c.phoneNumber, c.isEmergency)
        }
    }

    @Synchronized
    fun startSafeArrival(destination: String, expectedMinutes: Int, nowMs: Long): SafeArrivalTrip {
        val trip = SafeArrivalTrip(
            destination = destination.trim().ifEmpty { "destination" },
            startedAtMs = nowMs,
            expectedMinutes = expectedMinutes.coerceIn(1, 720),
            active = true,
        )
        activeTrip = trip
        save()
        return trip
    }

    @Synchronized
    fun markArrived(): SafeArrivalTrip? {
        val prev = activeTrip ?: return null
        activeTrip = null
        save()
        return prev.copy(active = false)
    }

    @Synchronized
    fun checkDuePrompt(nowMs: Long): String? {
        val trip = activeTrip ?: return null
        val elapsedMin = (nowMs - trip.startedAtMs) / 60_000L
        return if (elapsedMin >= trip.expectedMinutes) {
            "Check-in due for ${trip.destination}. Say I arrived, or say send my family a check-in."
        } else {
            null
        }
    }

    @Synchronized
    fun addNote(fromName: String, text: String, nowMs: Long) {
        if (text.isBlank()) return
        notes += FamilyNote(fromName.trim().ifEmpty { "Family" }, text.trim(), nowMs, heard = false)
        save()
    }

    @Synchronized
    fun nextUnreadNote(): FamilyNote? {
        val idx = notes.indexOfFirst { !it.heard }
        if (idx < 0) return null
        val note = notes[idx]
        notes[idx] = note.copy(heard = true)
        save()
        return note
    }

    @Synchronized
    fun contactCount(): Int = contacts.size

    private fun save() {
        val f = storageFile ?: return
        runCatching {
            f.parentFile?.mkdirs()
            val sb = StringBuilder()
            for (c in contacts.values) {
                sb.append("C\t").append(c.name).append('\t')
                    .append(c.relationship).append('\t')
                    .append(c.phoneNumber).append('\t')
                    .append(c.isEmergency).append('\n')
            }
            activeTrip?.let { t ->
                sb.append("T\t").append(t.destination).append('\t')
                    .append(t.startedAtMs).append('\t')
                    .append(t.expectedMinutes).append('\t')
                    .append(t.active).append('\n')
            }
            for (n in notes) {
                sb.append("N\t").append(n.fromName).append('\t')
                    .append(n.text.replace('\t', ' ')).append('\t')
                    .append(n.createdAtMs).append('\t')
                    .append(n.heard).append('\n')
            }
            f.writeText(sb.toString())
        }
    }

    private fun load() {
        val f = storageFile ?: return
        if (!f.exists()) return
        runCatching {
            for (line in f.readLines()) {
                if (line.isBlank()) continue
                val p = line.split('\t')
                when (p.firstOrNull()) {
                    "C" -> if (p.size >= 5) {
                        val c = TrustedContact(p[1], p[2], p[3], p[4].toBooleanStrictOrNull() ?: false)
                        contacts[c.relationship.ifEmpty { c.name.lowercase() }] = c
                    }
                    "T" -> if (p.size >= 5 && (p[4].toBooleanStrictOrNull() == true)) {
                        activeTrip = SafeArrivalTrip(
                            p[1],
                            p[2].toLongOrNull() ?: 0L,
                            p[3].toIntOrNull() ?: 30,
                            active = true,
                        )
                    }
                    "N" -> if (p.size >= 5) {
                        notes += FamilyNote(
                            p[1], p[2],
                            p[3].toLongOrNull() ?: 0L,
                            p[4].toBooleanStrictOrNull() ?: false,
                        )
                    }
                }
            }
        }
    }
}
