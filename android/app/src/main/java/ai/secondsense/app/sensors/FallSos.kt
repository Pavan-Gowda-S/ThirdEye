package ai.secondsense.app.sensors

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import java.util.Locale

/** Side effects of a confirmed fall: call, SMS with location, last known fix. Never throws. */
object FallSos {

    private fun granted(context: Context, permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    /** Auto-dial when CALL_PHONE is granted, otherwise open the dialer for the user to press call. */
    fun call(context: Context, number: String): String = try {
        val auto = granted(context, Manifest.permission.CALL_PHONE)
        context.startActivity(
            Intent(if (auto) Intent.ACTION_CALL else Intent.ACTION_DIAL, Uri.fromParts("tel", number, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        if (auto) "Calling your emergency contact." else "Opened the dialer. Press call."
    } catch (_: Throwable) {
        "I couldn't start the call."
    }

    /** Returns true if the SMS was handed to the system. */
    fun sendSms(context: Context, number: String, text: String): Boolean {
        if (!granted(context, Manifest.permission.SEND_SMS)) return false
        return try {
            @Suppress("DEPRECATION")
            val sms = if (Build.VERSION.SDK_INT >= 31) context.getSystemService(SmsManager::class.java)
            else SmsManager.getDefault()
            sms.sendTextMessage(number, null, text, null, null)
            true
        } catch (_: Throwable) {
            false
        }
    }

    /** Newest last-known fix from GPS or network. Never waits for a new fix; null if none. */
    fun lastLocation(context: Context): Location? {
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        return listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .mapNotNull { provider ->
                try { lm.getLastKnownLocation(provider) } catch (_: SecurityException) { null }
            }
            .maxByOrNull { it.time }
    }

    /** Start fresh GPS and network fixes during the countdown. [onFix] may run more than once. */
    fun requestFix(context: Context, onFix: (Location) -> Unit) {
        val lm = context.getSystemService(LocationManager::class.java) ?: return
        val executor = ContextCompat.getMainExecutor(context)
        for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            try {
                if (lm.isProviderEnabled(provider)) {
                    lm.getCurrentLocation(provider, null, executor) { loc -> loc?.let(onFix) }
                }
            } catch (_: SecurityException) {
            } catch (_: IllegalArgumentException) {
            }
        }
    }

    fun coordinates(location: Location): String =
        "%.6f, %.6f".format(Locale.US, location.latitude, location.longitude)

    fun message(location: Location?): String =
        if (location == null) "Third Eye SOS: Fall detected. Location unavailable."
        else "Third Eye SOS: Fall detected. Location: " +
            "https://maps.google.com/?q=${"%.6f,%.6f".format(Locale.US, location.latitude, location.longitude)}"
}
