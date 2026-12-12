package ai.secondsense.app.voice

import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor

/** A UPI payment QR (upi://pay?...), parsed. [qrAmount] is set only when the QR fixes an amount. */
data class UpiQrPayload(
    val payeeVpa: String,
    val merchantName: String,
    val qrAmount: Double?,
    val currency: String = "INR",
    val note: String? = null,
)

/** What to do with a scanned QR, given what the user said. */
sealed interface UpiResolution {
    data class Ready(val payload: UpiQrPayload, val amountRupees: Double) : UpiResolution
    /** The QR asks for a different amount than the user said. Cancel, and warn. */
    data class AmountMismatch(val payload: UpiQrPayload, val qrAmount: Double, val spokenAmount: Double) : UpiResolution
    /** Static QR and no spoken amount: ask the user for one. */
    data class NeedsAmount(val payload: UpiQrPayload) : UpiResolution
}

enum class UpiStatus { SUCCESS, FAILURE, SUBMITTED, UNKNOWN }

data class UpiTxnStatus(val status: UpiStatus, val txnId: String?, val responseCode: String?)

/**
 * Pure UPI helpers (no Android imports): parse a scanned QR, decide the amount, build the
 * upi://pay link the UPI app opens, and read the app's result. Money logic, so it is unit-tested.
 */
object UpiPaymentParser {

    /** Only rupees are supported. Other currencies are rejected rather than paid in the wrong unit. */
    fun parseQr(raw: String?): UpiQrPayload? {
        val s = raw?.trim() ?: return null
        val lower = s.lowercase(Locale.ROOT)
        if (!(lower == "upi://pay" || lower.startsWith("upi://pay?"))) return null
        val p = params(s)
        val payee = p["pa"]?.takeIf { it.isNotBlank() } ?: return null
        val currency = p["cu"]?.takeIf { it.isNotBlank() } ?: "INR"
        if (!currency.equals("INR", ignoreCase = true)) return null
        return UpiQrPayload(
            payeeVpa = payee,
            merchantName = p["pn"]?.takeIf { it.isNotBlank() } ?: payee,
            qrAmount = p["am"]?.toDoubleOrNull()?.takeIf { it > 0.0 },
            note = p["tn"]?.takeIf { it.isNotBlank() },
        )
    }

    fun resolvePayment(qr: UpiQrPayload, spokenAmount: Double?): UpiResolution {
        val qrAmt = qr.qrAmount
        if (spokenAmount != null && qrAmt != null && abs(spokenAmount - qrAmt) > 0.01) {
            return UpiResolution.AmountMismatch(qr, qrAmt, spokenAmount)
        }
        return when {
            spokenAmount != null -> UpiResolution.Ready(qr, spokenAmount)
            qrAmt != null -> UpiResolution.Ready(qr, qrAmt)
            else -> UpiResolution.NeedsAmount(qr)
        }
    }

    fun buildUpiUri(qr: UpiQrPayload, amountRupees: Double): String {
        val am = String.format(Locale.US, "%.2f", amountRupees)
        return "upi://pay?pa=${enc(qr.payeeVpa)}&pn=${enc(qr.merchantName)}&am=$am&cu=INR"
    }

    /** The UPI app returns "Status=SUCCESS&txnId=…&responseCode=…" in its "response" extra. */
    fun parseUpiResult(response: String?): UpiTxnStatus {
        if (response.isNullOrBlank()) return UpiTxnStatus(UpiStatus.UNKNOWN, null, null)
        val p = pairs(response)
        val status = when (p["status"]?.uppercase(Locale.ROOT)) {
            "SUCCESS" -> UpiStatus.SUCCESS
            "FAILURE" -> UpiStatus.FAILURE
            "SUBMITTED" -> UpiStatus.SUBMITTED
            else -> UpiStatus.UNKNOWN
        }
        return UpiTxnStatus(status, p["txnid"], p["responsecode"])
    }

    /** "50", "50.5" -> 50.0; "fifty", "fifty five", "one hundred twenty" -> the number; else null. */
    fun parseSpokenAmount(transcript: String?): Double? {
        val t = transcript?.lowercase(Locale.ROOT) ?: return null
        Regex("""\d+(\.\d+)?""").find(t)?.value?.toDoubleOrNull()?.let { return it.takeIf { v -> v > 0.0 } }
        var total = 0
        var cur = 0
        var any = false
        for (tok in t.split(Regex("[^a-z]+")).filter { it.isNotEmpty() }) {
            val v = NUMBER_WORDS[tok] ?: continue
            any = true
            if (v == 100) cur = maxOf(cur, 1) * 100 else cur += v
        }
        total += cur
        return if (any && total > 0) total.toDouble() else null
    }

    /** "50" for whole rupees, "50.50" otherwise: what the voice says. */
    fun formatRupees(amount: Double): String =
        if (amount == floor(amount)) amount.toLong().toString() else String.format(Locale.US, "%.2f", amount)

    private val NUMBER_WORDS = mapOf(
        "zero" to 0, "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6,
        "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10, "eleven" to 11, "twelve" to 12,
        "thirteen" to 13, "fourteen" to 14, "fifteen" to 15, "sixteen" to 16, "seventeen" to 17,
        "eighteen" to 18, "nineteen" to 19, "twenty" to 20, "thirty" to 30, "forty" to 40,
        "fifty" to 50, "sixty" to 60, "seventy" to 70, "eighty" to 80, "ninety" to 90, "hundred" to 100,
    )

    private fun params(s: String): Map<String, String> = pairs(s.substringAfter('?', ""))

    private fun pairs(s: String): Map<String, String> =
        s.split('&').filter { it.contains('=') }.associate { part ->
            val (k, v) = part.split('=', limit = 2)
            k.lowercase(Locale.ROOT) to decode(v)
        }

    private fun decode(v: String): String = runCatching { URLDecoder.decode(v, "UTF-8") }.getOrDefault(v)

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}
