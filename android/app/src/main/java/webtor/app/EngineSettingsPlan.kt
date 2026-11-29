package webtor.app

import webtor.core.EngineClient

/**
 * Pure Settings → Engine request planner (Android mirror of desktop EngineSettings
 * statics). LibrarySession feeds [DeviceConditions] + [EngineSettingsSnapshot] and
 * posts through [applyEngineRequests]; this module owns no JNI or prefs.
 *
 * Android 2.7.0 rule: seeding posts always send uploadRateBytesSec = 0.
 */
data class DeviceConditions(
    val connected: Boolean = true,
    val wifi: Boolean = true,
    val metered: Boolean = false,
    val charging: Boolean = true,
    val batteryPercent: Int = -1,
    val playing: Boolean = false,
)

/** Settings values the planner needs — not the full UiState surface. */
data class EngineSettingsSnapshot(
    val maxPeers: Int,
    val downloadRateKiB: Int,
    val idleDropMinutes: Int,
    /** Already-resolved MiB (Auto or manual). */
    val ramCacheMiB: Int,
    val seedingEnabled: Boolean,
    val seedRatioMilli: Int,
    val seedTimeMinutes: Int,
    val seedWiFiOnly: Boolean,
    val seedChargingOnly: Boolean,
    val networkPolicy: TransferNetworkPolicy,
    val pauseOnLowBattery: Boolean,
    val antiDpiEnabled: Boolean,
    val peerExploration: Boolean = Policy.engine.peerExploration,
    val ghostMode: Boolean = Policy.engine.ghostMode,
    val ghostProMode: Boolean = Policy.engine.ghostProMode,
    val claudeSeekMode: Boolean = Policy.engine.claudeSeekMode,
    val hedgeRequests: Boolean = Policy.engine.hedgeRequests,
    val slowPeerYield: Boolean = Policy.engine.slowPeerYield,
    val dropChokers: Boolean = Policy.engine.dropChokers,
    val deadlineSeek: Boolean = Policy.engine.deadlineSeek,
    val fastPeerSearch: Boolean = Policy.engine.fastPeerSearch,
)

data class EngineRequest(
    val path: String,
    val body: Map<String, Any>,
)

object EngineSettingsPlan {
    fun networkAllowed(s: EngineSettingsSnapshot, c: DeviceConditions): Boolean {
        if (!c.connected) return false
        return when (s.networkPolicy) {
            TransferNetworkPolicy.WIFI_ONLY -> c.wifi
            TransferNetworkPolicy.UNMETERED -> !c.metered
            TransferNetworkPolicy.ANY -> true
        }
    }

    fun batteryPaused(s: EngineSettingsSnapshot, c: DeviceConditions): Boolean {
        val threshold = Policy.settings.pauseOnLowBattery.batteryPercent
        return s.pauseOnLowBattery && c.batteryPercent >= 0 && c.batteryPercent <= threshold && !c.charging
    }

    fun seedingAllowed(s: EngineSettingsSnapshot, c: DeviceConditions): Boolean =
        networkAllowed(s, c) &&
            c.connected &&
            (!s.seedWiFiOnly || c.wifi) &&
            (!s.seedChargingOnly || c.charging) &&
            !c.playing

    fun payloadAllowed(s: EngineSettingsSnapshot, c: DeviceConditions): Boolean =
        networkAllowed(s, c) && !batteryPaused(s, c)

    fun startRequests(s: EngineSettingsSnapshot, c: DeviceConditions): List<EngineRequest> =
        Policy.engine.startOrder.map { field -> requestForField(field, s, c) }

    fun requestsFor(key: String, s: EngineSettingsSnapshot, c: DeviceConditions): List<EngineRequest> {
        val fields = when {
            key == "maxPeers" -> listOf("maxPeers")
            key == "downloadRateKiB" -> listOf("downloadRateBytesSec")
            key == "idleDropMinutes" -> listOf("idleDropMinutes")
            key == "ramCacheAuto" || key == "ramCacheMiB" -> listOf("ramCacheBytes")
            key.startsWith("seed") -> listOf("seeding")
            key == "antiDpiEnabled" -> listOf("bypass")
            key == "networkPolicy" || key == "pauseOnLowBattery" -> listOf("payloadTransfersAllowed", "seeding")
            else -> emptyList()
        }
        return fields.map { requestForField(it, s, c) }
    }

    private fun settingsRequest(field: String, value: Any): EngineRequest =
        EngineRequest("/settings", mapOf(field to value))

    private fun seedingRequest(s: EngineSettingsSnapshot, c: DeviceConditions): EngineRequest =
        EngineRequest(
            "/settings",
            mapOf(
                "seedingEnabled" to s.seedingEnabled,
                "seedingAllowed" to seedingAllowed(s, c),
                "seedRatioMilli" to s.seedRatioMilli,
                "seedTimeMinutes" to s.seedTimeMinutes,
                // Android 2.7.0: unlimited upload; ignore seedUploadKiB.
                "uploadRateBytesSec" to 0L,
            ),
        )

    private fun requestForField(field: String, s: EngineSettingsSnapshot, c: DeviceConditions): EngineRequest =
        when (field) {
            "maxPeers" -> settingsRequest("maxPeers", s.maxPeers)
            "downloadRateBytesSec" -> settingsRequest("downloadRateBytesSec", s.downloadRateKiB.toLong() * 1024L)
            "dialRatePerSec" -> {
                val rate = if (s.fastPeerSearch) {
                    Policy.engine.fastPeerSearchDialRatePerSec
                } else {
                    Policy.engine.dialRatePerSec
                }
                settingsRequest("dialRatePerSec", rate.coerceIn(10, 80))
            }
            "idleDropMinutes" -> settingsRequest("idleDropMinutes", s.idleDropMinutes)
            "ramCacheBytes" -> settingsRequest("ramCacheBytes", s.ramCacheMiB.toLong() * 1024L * 1024L)
            "seeding" -> seedingRequest(s, c)
            "payloadTransfersAllowed" -> settingsRequest("payloadTransfersAllowed", payloadAllowed(s, c))
            "bypass" -> EngineRequest("/bypass", mapOf("enabled" to s.antiDpiEnabled))
            "peerExploration" -> settingsRequest("peerExploration", s.peerExploration)
            "ghostMode" -> settingsRequest("ghostMode", s.ghostMode)
            "ghostProMode" -> settingsRequest("ghostProMode", s.ghostProMode)
            "claudeSeekMode" -> settingsRequest("claudeSeekMode", s.claudeSeekMode)
            "hedgeRequests" -> settingsRequest("hedgeRequests", s.hedgeRequests)
            "slowPeerYield" -> settingsRequest("slowPeerYield", s.slowPeerYield)
            "dropChokers" -> settingsRequest("dropChokers", s.dropChokers)
            "deadlineSeek" -> settingsRequest("deadlineSeek", s.deadlineSeek)
            else -> settingsRequest(field, enginePolicyValue(field))
        }

    private fun enginePolicyValue(field: String): Any = when (field) {
        "peerExploration" -> Policy.engine.peerExploration
        "ghostMode" -> Policy.engine.ghostMode
        "ghostProMode" -> Policy.engine.ghostProMode
        "claudeSeekMode" -> Policy.engine.claudeSeekMode
        "hedgeRequests" -> Policy.engine.hedgeRequests
        "slowPeerYield" -> Policy.engine.slowPeerYield
        "dropChokers" -> Policy.engine.dropChokers
        "deadlineSeek" -> Policy.engine.deadlineSeek
        else -> error("EngineSettingsPlan: unknown startOrder field $field")
    }
}

fun UiState.toEngineSettingsSnapshot(resolvedRamCacheMiB: Int = ramCacheMiB): EngineSettingsSnapshot =
    EngineSettingsSnapshot(
        maxPeers = maxPeers,
        downloadRateKiB = downloadRateKiB,
        idleDropMinutes = idleDropMinutes,
        ramCacheMiB = resolvedRamCacheMiB,
        seedingEnabled = seedingEnabled,
        seedRatioMilli = seedRatioMilli,
        seedTimeMinutes = seedTimeMinutes,
        seedWiFiOnly = seedWiFiOnly,
        seedChargingOnly = seedChargingOnly,
        networkPolicy = networkPolicy,
        pauseOnLowBattery = pauseOnLowBattery,
        antiDpiEnabled = antiDpiEnabled,
        peerExploration = peerExploration,
        ghostMode = ghostMode,
        ghostProMode = ghostProMode,
        claudeSeekMode = claudeSeekMode,
        hedgeRequests = hedgeRequests,
        slowPeerYield = slowPeerYield,
        dropChokers = dropChokers,
        deadlineSeek = Policy.engine.deadlineSeek,
        fastPeerSearch = fastPeerSearch,
    )

/** Posts planned requests through typed EngineClient methods (post is private). */
fun EngineClient.applyEngineRequests(requests: List<EngineRequest>) {
    for (req in requests) {
        when (req.path) {
            "/bypass" -> setBypass(req.body["enabled"] as Boolean)
            "/settings" -> when {
                req.body.containsKey("seedingEnabled") -> setSeeding(
                    enabled = req.body["seedingEnabled"] as Boolean,
                    allowed = req.body["seedingAllowed"] as Boolean,
                    ratioMilli = req.body["seedRatioMilli"] as Int,
                    minutes = req.body["seedTimeMinutes"] as Int,
                    uploadKiB = 0,
                )
                req.body.containsKey("maxPeers") -> setMaxPeers(req.body["maxPeers"] as Int)
                req.body.containsKey("downloadRateBytesSec") ->
                    setDownloadRateBytesSec((req.body["downloadRateBytesSec"] as Number).toLong())
                req.body.containsKey("dialRatePerSec") ->
                    setDialRatePerSec(req.body["dialRatePerSec"] as Int)
                req.body.containsKey("peerExploration") ->
                    setPeerExploration(req.body["peerExploration"] as Boolean)
                req.body.containsKey("ghostMode") -> setGhostMode(req.body["ghostMode"] as Boolean)
                req.body.containsKey("ghostProMode") -> setGhostProMode(req.body["ghostProMode"] as Boolean)
                req.body.containsKey("claudeSeekMode") -> setClaudeSeekMode(req.body["claudeSeekMode"] as Boolean)
                req.body.containsKey("hedgeRequests") -> setHedgeRequests(req.body["hedgeRequests"] as Boolean)
                req.body.containsKey("slowPeerYield") -> setSlowPeerYield(req.body["slowPeerYield"] as Boolean)
                req.body.containsKey("dropChokers") -> setDropChokers(req.body["dropChokers"] as Boolean)
                req.body.containsKey("deadlineSeek") -> setDeadlineSeek(req.body["deadlineSeek"] as Boolean)
                req.body.containsKey("idleDropMinutes") ->
                    setIdleDropMinutes(req.body["idleDropMinutes"] as Int)
                req.body.containsKey("ramCacheBytes") -> {
                    val miB = ((req.body["ramCacheBytes"] as Number).toLong() / (1024L * 1024L)).toInt()
                    setRamCacheMiB(miB)
                }
                req.body.containsKey("payloadTransfersAllowed") ->
                    setPayloadTransfersAllowed(req.body["payloadTransfersAllowed"] as Boolean)
                else -> error("EngineSettingsPlan: unsupported settings body ${req.body.keys}")
            }
            else -> error("EngineSettingsPlan: unsupported path ${req.path}")
        }
    }
}

