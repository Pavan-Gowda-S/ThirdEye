package ai.secondsense.app.voice

import android.content.SharedPreferences

/** One UPI payment attempt, remembered on this phone only. */
data class UpiRecord(val merchant: String, val amountRupees: Double, val status: UpiStatus, val timestampMs: Long)

/** The last 20 UPI attempts, kept in SharedPreferences. Nothing is sent off the phone. */
class UpiHistoryStore(private val prefs: SharedPreferences) {

    fun add(r: UpiRecord) {
        val rows = (listOf(r) + all()).take(MAX).joinToString("\n") {
            "${it.merchant.replace('\t', ' ').replace('\n', ' ')}\t${it.amountRupees}\t${it.status.name}\t${it.timestampMs}"
        }
        prefs.edit().putString(KEY, rows).apply()
    }

    fun latest(): UpiRecord? = all().firstOrNull()

    fun all(): List<UpiRecord> = prefs.getString(KEY, "").orEmpty().lines().mapNotNull { line ->
        val p = line.split('\t')
        if (p.size != 4) return@mapNotNull null
        UpiRecord(
            merchant = p[0],
            amountRupees = p[1].toDoubleOrNull() ?: return@mapNotNull null,
            status = runCatching { UpiStatus.valueOf(p[2]) }.getOrDefault(UpiStatus.UNKNOWN),
            timestampMs = p[3].toLongOrNull() ?: 0L,
        )
    }

    private companion object {
        const val KEY = "records"
        const val MAX = 20
    }
}
