package ai.secondsense.app.dashboard

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.IBinder
import android.os.PowerManager
import ai.secondsense.app.R
import kotlin.concurrent.thread

/** Holds the dashboard server outside the Activity, so it survives backgrounding and screen-off. */
object DashboardHost {
    @Volatile var server: DashboardServer? = null
}

/**
 * Runs the laptop dashboard as a foreground service. The notification shows the Wi-Fi address
 * (http://<phone-ip>:8085/), so it can be read without opening the app. Started from MainActivity.
 */
class DashboardService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Dashboard", NotificationManager.IMPORTANCE_LOW))
        // Keep the Wi-Fi radio and CPU awake while the dashboard runs, so screen-off does not cut it.
        if (wakeLock == null) {
            wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SecondSense:dashboard").apply { acquire() }
        }
        if (wifiLock == null) {
            wifiLock = getSystemService(WifiManager::class.java)
                ?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "SecondSense:dashboard")
                ?.apply { setReferenceCounted(false); acquire() }
        }
        startForeground(NOTIF_ID, notification())   // refreshes the address each time the app opens
        if (DashboardHost.server == null) {
            thread(name = "dashboard-start") {
                val srv = DashboardServer()
                if (srv.startWithRetry()) DashboardHost.server = srv
                getSystemService(NotificationManager::class.java).notify(NOTIF_ID, notification())
            }
        }
        return START_STICKY
    }

    private fun notification(): Notification {
        val ip = DashboardServer.localIpAddress(this)
        val text = when {
            DashboardHost.server == null -> "Starting dashboard..."
            ip == null -> "Dashboard running, but the phone is not on Wi-Fi."
            else -> "On your laptop (same Wi-Fi), open: http://$ip:8085/"
        }
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Third Eye dashboard")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        DashboardHost.server?.stop()
        DashboardHost.server = null
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
        wifiLock?.takeIf { it.isHeld }?.release()
        wifiLock = null
        super.onDestroy()
    }

    private companion object {
        const val CHANNEL = "dashboard"
        const val NOTIF_ID = 8085
    }
}
