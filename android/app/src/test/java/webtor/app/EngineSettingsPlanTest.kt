package webtor.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineSettingsPlanTest {
    private fun snapshot(
        networkPolicy: TransferNetworkPolicy = TransferNetworkPolicy.ANY,
        pauseOnLowBattery: Boolean = false,
        seedingEnabled: Boolean = true,
        seedWiFiOnly: Boolean = false,
        seedChargingOnly: Boolean = false,
        seedRatioMilli: Int = 2000,
        seedTimeMinutes: Int = 180,
        ramCacheMiB: Int = 64,
    ) = EngineSettingsSnapshot(
        maxPeers = 55,
        downloadRateKiB = 0,
        idleDropMinutes = 15,
        ramCacheMiB = ramCacheMiB,
        seedingEnabled = seedingEnabled,
        seedRatioMilli = seedRatioMilli,
        seedTimeMinutes = seedTimeMinutes,
        seedWiFiOnly = seedWiFiOnly,
        seedChargingOnly = seedChargingOnly,
        networkPolicy = networkPolicy,
        pauseOnLowBattery = pauseOnLowBattery,
        antiDpiEnabled = false,
    )

    @Test
    fun startRequestsFollowPolicyOrderWithAndroidUploadZero() {
        val s = snapshot(ramCacheMiB = 128)
        val c = DeviceConditions()
        val r = EngineSettingsPlan.startRequests(s, c)
        assertEquals(Policy.engine.startOrder.size, r.size)
        assertEquals("/settings", r[0].path)
        assertEquals(55, r[0].body["maxPeers"])
        assertEquals(0L, r[1].body["downloadRateBytesSec"])
        assertEquals(30, r[2].body["dialRatePerSec"])
        val seeding = r[Policy.engine.startOrder.indexOf("seeding")]
        assertEquals(true, seeding.body["seedingEnabled"])
        assertEquals(true, seeding.body["seedingAllowed"])
        assertEquals(2000, seeding.body["seedRatioMilli"])
        assertEquals(180, seeding.body["seedTimeMinutes"])
        assertEquals(0L, seeding.body["uploadRateBytesSec"])
        val bypass = r.last()
        assertEquals("/bypass", bypass.path)
        assertEquals(false, bypass.body["enabled"])
    }

    @Test
    fun seedingPausesWhilePlayingOrOffWifiWhenAsked() {
        val s = snapshot(seedWiFiOnly = true)
        val playing = DeviceConditions(playing = true)
        assertFalse(EngineSettingsPlan.seedingAllowed(s, playing))
        val offWifi = DeviceConditions(wifi = false)
        assertFalse(EngineSettingsPlan.seedingAllowed(s, offWifi))
        assertTrue(EngineSettingsPlan.seedingAllowed(s, DeviceConditions()))
    }

    @Test
    fun networkAndBatteryGatesMatchTransferRules() {
        val wifiOnly = snapshot(networkPolicy = TransferNetworkPolicy.WIFI_ONLY)
        assertFalse(EngineSettingsPlan.networkAllowed(wifiOnly, DeviceConditions(wifi = false)))
        val low = snapshot(pauseOnLowBattery = true)
        val device = DeviceConditions(charging = false, batteryPercent = 10)
        assertTrue(EngineSettingsPlan.batteryPaused(low, device))
        assertFalse(EngineSettingsPlan.payloadAllowed(low, device))
    }

    @Test
    fun requestsForSeedAndNetworkMatchDesktopFieldMap() {
        val s = snapshot(seedingEnabled = false)
        val seeding = EngineSettingsPlan.requestsFor("seedingEnabled", s, DeviceConditions())
        assertEquals(1, seeding.size)
        assertEquals(0L, seeding[0].body["uploadRateBytesSec"])
        assertEquals(false, seeding[0].body["seedingEnabled"])
        val net = EngineSettingsPlan.requestsFor("networkPolicy", s, DeviceConditions())
        assertEquals(2, net.size)
        assertTrue(net[0].body.containsKey("payloadTransfersAllowed"))
        assertTrue(net[1].body.containsKey("seedingEnabled"))
    }
}
