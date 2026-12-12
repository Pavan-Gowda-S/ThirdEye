package ai.secondsense.app.dashboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The dashboard address must be the Wi-Fi one, not a USB-tether address that happens to come first. */
class DashboardAddressTest {

    @Test
    fun prefersWlanOverUsbInterface() {
        val picked = DashboardServer.preferWifi(listOf(
            "rndis0" to "192.0.0.2",
            "wlan0" to "192.168.1.5",
        ))
        assertEquals("192.168.1.5", picked)
    }

    @Test
    fun fallsBackToFirstCandidateWhenNoWlan() {
        assertEquals("192.0.0.2", DashboardServer.preferWifi(listOf("rndis0" to "192.0.0.2")))
    }

    @Test
    fun nothingWhenNoAddresses() {
        assertNull(DashboardServer.preferWifi(emptyList()))
    }
}
