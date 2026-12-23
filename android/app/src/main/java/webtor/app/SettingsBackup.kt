package webtor.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

const val SETTINGS_BACKUP_VERSION = 1
const val SETTINGS_BACKUP_APP = "webtor"
const val SETTINGS_BACKUP_MAX_BYTES = 10 * 1024 * 1024

class SettingsBackupException(message: String) : IllegalArgumentException(message)

data class BackupMagnet(
    val key: String,
    val title: String,
    val magnet: String,
    val directPlay: Boolean = Policy.settings.directPlayDefault.default,
    val addedAt: Long = 0L,
)

data class BackupSettings(
    val maxPeers: Int = Policy.settings.maxPeers.default,
    val ramCacheMiB: Int = Policy.settings.ramCacheMiB.default,
    val ramCacheAuto: Boolean = Policy.settings.ramCacheAuto.default,
    val seedingEnabled: Boolean = Policy.settings.seedingEnabled.default,
    val seedRatioMilli: Int = Policy.settings.seedRatioMilli.default,
    val seedTimeMinutes: Int = Policy.settings.seedTimeMinutes.default,
    val seedUploadKiB: Int = Policy.settings.seedUploadKiB.default,
    val seedWiFiOnly: Boolean = Policy.settings.seedWiFiOnly.default,
    val seedChargingOnly: Boolean = Policy.settings.seedChargingOnly.default,
    val darkTheme: Boolean = Policy.settings.darkTheme.default,
    val appTheme: AppTheme = AppTheme.valueOf(Policy.settings.appTheme.default),
    val homeLayout: HomeLayout = HomeLayout.Big,
    val noLibrary: Boolean = false,
    val dynamicColors: Boolean = Policy.settings.dynamicColors.default,
    val reducedEffects: Boolean = Policy.settings.reducedEffects.default,
    val directPlayDefault: Boolean = Policy.settings.directPlayDefault.default,
    val playbackMethod: PlaybackMethod = PlaybackMethod.valueOf(Policy.settings.playbackMethod.default),
    val antiDpiEnabled: Boolean = Policy.settings.antiDpiEnabled.default,
    val dnsMode: TrackerDnsMode = TrackerDnsMode.System,
    val dnsCustom: String = "",
    val networkPolicy: TransferNetworkPolicy = TransferNetworkPolicy.valueOf(Policy.settings.networkPolicy.default),
    val idleDropMinutes: Int = Policy.settings.idleDropMinutes.default,
    val pauseOnLowBattery: Boolean = Policy.settings.pauseOnLowBattery.default,
    val downloadRateKiB: Int = Policy.settings.downloadRateKiB.default,
    val builtInPlayer: Boolean = Policy.settings.builtInPlayer.default,
    val rememberBrightness: Boolean = Policy.settings.rememberBrightness.default,
    val playerAspect: PlayerAspect = PlayerAspect.FIT,
    val forceTvMode: Boolean = false,
)

data class SettingsBackup(
    val version: Int = SETTINGS_BACKUP_VERSION,
    val exportedAt: Long = 0L,
    val settings: BackupSettings = BackupSettings(),
    val trackPrefs: Map<String, String> = emptyMap(),
    val magnets: List<BackupMagnet> = emptyList(),
)

fun encodeSettingsBackup(backup: SettingsBackup): String {
    val s = backup.settings
    val settingsObj = JSONObject().apply {
        put("maxPeers", s.maxPeers)
        put("ramCacheMiB", s.ramCacheMiB)
        put("ramCacheAuto", s.ramCacheAuto)
        put("seedingEnabled", s.seedingEnabled)
        put("seedRatioMilli", s.seedRatioMilli)
        put("seedTimeMinutes", s.seedTimeMinutes)
        put("seedUploadKiB", s.seedUploadKiB)
        put("seedWiFiOnly", s.seedWiFiOnly)
        put("seedChargingOnly", s.seedChargingOnly)
        put("darkTheme", s.darkTheme)
        put("appTheme", s.appTheme.name)
        put("homeLayout", s.homeLayout.name)
        put("noLibrary", s.noLibrary)
        put("dynamicColors", s.dynamicColors)
        put("reducedEffects", s.reducedEffects)
        put("directPlayDefault", s.directPlayDefault)
        put("playbackMethod", s.playbackMethod.name)
        put("antiDpiEnabled", s.antiDpiEnabled)
        put("trackerDnsMode", s.dnsMode.id)
        put("trackerDnsCustom", s.dnsCustom)
        put("networkPolicy", s.networkPolicy.name)
        put("idleDropMinutes", s.idleDropMinutes)
        put("pauseOnLowBattery", s.pauseOnLowBattery)
        put("downloadRateKiB", s.downloadRateKiB)
        put("builtInPlayer", s.builtInPlayer)
        put("rememberBrightness", s.rememberBrightness)
        put("playerAspect", s.playerAspect.name)
        put("forceTvMode", s.forceTvMode)
    }

    val trackPrefsObj = JSONObject()
    backup.trackPrefs.toSortedMap().forEach { (k, v) -> trackPrefsObj.put(k, v) }

    val magnetsArr = JSONArray()
    backup.magnets.forEach { m ->
        magnetsArr.put(
            JSONObject().apply {
                put("key", m.key)
                put("title", m.title)
                put("magnet", m.magnet)
                put("directPlay", m.directPlay)
                put("addedAt", m.addedAt)
            },
        )
    }

    return JSONObject().apply {
        put("app", SETTINGS_BACKUP_APP)
        put("version", backup.version)
        put("exportedAt", backup.exportedAt)
        put("settings", settingsObj)
        put("trackPrefs", trackPrefsObj)
        put("magnets", magnetsArr)
    }.toString(2)
}

fun decodeSettingsBackup(raw: String): SettingsBackup {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) {
        throw SettingsBackupException("Backup file is empty.")
    }
    val root = try {
        JSONObject(trimmed)
    } catch (_: JSONException) {
        throw SettingsBackupException("Backup file is not valid JSON.")
    }

    if (root.has("app") && !root.isNull("app")) {
        val app = root.opt("app") as? String
            ?: throw SettingsBackupException("Not a Torrent Player backup file.")
        if (app != SETTINGS_BACKUP_APP) {
            throw SettingsBackupException("Not a Torrent Player backup file.")
        }
    }

    val versionAny = root.opt("version")
    val version = when (versionAny) {
        is Int -> versionAny
        is Long -> versionAny.toInt()
        is Number -> if (versionAny.toDouble() == versionAny.toInt().toDouble()) versionAny.toInt() else null
        else -> null
    } ?: throw SettingsBackupException("Backup file is missing a valid format version.")

    if (version < 1) {
        throw SettingsBackupException("Backup file has an invalid format version ($version).")
    }
    if (version > SETTINGS_BACKUP_VERSION) {
        throw SettingsBackupException(
            "Unsupported backup version $version. Update Torrent Player to import this file.",
        )
    }

    val hasSettings = root.has("settings") && !root.isNull("settings")
    val hasMagnets = root.has("magnets") && !root.isNull("magnets")
    if (!hasSettings && !hasMagnets) {
        throw SettingsBackupException("Not a Torrent Player backup file.")
    }

    val settingsObj = if (hasSettings) {
        root.optJSONObject("settings")
            ?: throw SettingsBackupException("Invalid 'settings' section in backup file.")
    } else {
        JSONObject()
    }

    val defaults = BackupSettings()
    val parsedSettings = BackupSettings(
        maxPeers = settingsObj.strictOptInt("maxPeers", defaults.maxPeers)
            .coerceIn(Policy.settings.maxPeers.min, Policy.settings.maxPeers.max),
        ramCacheMiB = settingsObj.strictOptInt("ramCacheMiB", defaults.ramCacheMiB)
            .coerceIn(RAM_CACHE_STEPS_MIB.first(), RAM_CACHE_STEPS_MIB.last()),
        ramCacheAuto = settingsObj.strictOptBoolean("ramCacheAuto", defaults.ramCacheAuto),
        seedingEnabled = settingsObj.strictOptBoolean("seedingEnabled", defaults.seedingEnabled),
        seedRatioMilli = coerceSeedRatioMilli(
            settingsObj.strictOptInt("seedRatioMilli", defaults.seedRatioMilli),
            defaults.seedRatioMilli,
        ),
        seedTimeMinutes = coerceSeedTimeMinutes(
            settingsObj.strictOptInt("seedTimeMinutes", defaults.seedTimeMinutes),
            defaults.seedTimeMinutes,
        ),
        seedUploadKiB = settingsObj.strictOptInt("seedUploadKiB", defaults.seedUploadKiB)
            .coerceIn(Policy.settings.seedUploadKiB.min, Policy.settings.seedUploadKiB.max),
        seedWiFiOnly = settingsObj.strictOptBoolean("seedWiFiOnly", defaults.seedWiFiOnly),
        seedChargingOnly = settingsObj.strictOptBoolean("seedChargingOnly", defaults.seedChargingOnly),
        darkTheme = settingsObj.strictOptBoolean("darkTheme", defaults.darkTheme),
        appTheme = settingsObj.strictOptString("appTheme", defaults.appTheme.name)
            .let { name -> AppTheme.entries.firstOrNull { it.name == name } ?: defaults.appTheme },
        homeLayout = settingsObj.strictOptString("homeLayout", defaults.homeLayout.name)
            .let { name -> HomeLayout.entries.firstOrNull { it.name == name } ?: defaults.homeLayout },
        noLibrary = settingsObj.strictOptBoolean("noLibrary", defaults.noLibrary),
        dynamicColors = settingsObj.strictOptBoolean("dynamicColors", defaults.dynamicColors),
        reducedEffects = settingsObj.strictOptBoolean("reducedEffects", defaults.reducedEffects),
        directPlayDefault = settingsObj.strictOptBoolean("directPlayDefault", defaults.directPlayDefault),
        playbackMethod = settingsObj.strictOptString("playbackMethod", defaults.playbackMethod.name)
            .let { name -> PlaybackMethod.entries.firstOrNull { it.name == name } ?: defaults.playbackMethod },
        antiDpiEnabled = settingsObj.strictOptBoolean("antiDpiEnabled", defaults.antiDpiEnabled),
        dnsMode = TrackerDnsMode.parse(settingsObj.strictOptString("trackerDnsMode", defaults.dnsMode.id)),
        dnsCustom = settingsObj.strictOptString("trackerDnsCustom", defaults.dnsCustom).trim(),
        networkPolicy = settingsObj.strictOptString("networkPolicy", defaults.networkPolicy.name)
            .let { name -> TransferNetworkPolicy.entries.firstOrNull { it.name == name } ?: defaults.networkPolicy },
        idleDropMinutes = settingsObj.strictOptInt("idleDropMinutes", defaults.idleDropMinutes)
            .coerceIn(Policy.settings.idleDropMinutes.min, Policy.settings.idleDropMinutes.max),
        pauseOnLowBattery = settingsObj.strictOptBoolean("pauseOnLowBattery", defaults.pauseOnLowBattery),
        downloadRateKiB = settingsObj.strictOptInt("downloadRateKiB", defaults.downloadRateKiB)
            .coerceAtLeast(0),
        builtInPlayer = settingsObj.strictOptBoolean("builtInPlayer", defaults.builtInPlayer),
        rememberBrightness = settingsObj.strictOptBoolean("rememberBrightness", defaults.rememberBrightness),
        playerAspect = settingsObj.strictOptString("playerAspect", defaults.playerAspect.name)
            .let { name -> PlayerAspect.entries.firstOrNull { it.name == name } ?: defaults.playerAspect },
        forceTvMode = settingsObj.strictOptBoolean("forceTvMode", defaults.forceTvMode),
    )

    val trackPrefs = linkedMapOf<String, String>()
    if (root.has("trackPrefs") && !root.isNull("trackPrefs")) {
        val tpObj = root.optJSONObject("trackPrefs")
            ?: throw SettingsBackupException("Invalid 'trackPrefs' section in backup file.")
        val keys = tpObj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = tpObj.opt(k) as? String
                ?: throw SettingsBackupException("Invalid track preference for '$k'.")
            if (k.isNotBlank()) trackPrefs[k] = v
        }
    }

    val magnets = mutableListOf<BackupMagnet>()
    val seenKeys = hashSetOf<String>()
    if (hasMagnets) {
        val arr = root.optJSONArray("magnets")
            ?: throw SettingsBackupException("Invalid 'magnets' section in backup file.")
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i)
                ?: throw SettingsBackupException("Invalid magnet entry at index $i.")
            val magnet = (item.opt("magnet") as? String)?.trim()
                ?: throw SettingsBackupException("Magnet entry at index $i is missing a magnet link.")
            if (!magnet.startsWith("magnet:?", ignoreCase = true)) {
                throw SettingsBackupException("Magnet entry at index $i is not a valid magnet link.")
            }
            val parsedHash = infoHashFromMagnet(magnet)
                ?: throw SettingsBackupException("Magnet entry at index $i has no valid infohash.")
            val rawKey = if (item.has("key") && !item.isNull("key")) {
                (item.opt("key") as? String)?.trim().orEmpty()
            } else {
                ""
            }
            val key = (if (isLikelyInfoHash(rawKey)) rawKey else parsedHash).lowercase()
            if (!seenKeys.add(key)) continue
            val title = if (item.has("title") && !item.isNull("title")) {
                (item.opt("title") as? String)?.trim().orEmpty()
            } else {
                ""
            }
            val directPlay = item.strictOptBoolean("directPlay", parsedSettings.directPlayDefault)
            val addedAt = item.strictOptLong("addedAt", 0L).coerceAtLeast(0L)
            magnets += BackupMagnet(
                key = key,
                title = title,
                magnet = magnet,
                directPlay = directPlay,
                addedAt = addedAt,
            )
        }
    }

    val exportedAt = root.strictOptLong("exportedAt", 0L).coerceAtLeast(0L)
    return SettingsBackup(
        version = version,
        exportedAt = exportedAt,
        settings = parsedSettings,
        trackPrefs = trackPrefs,
        magnets = magnets,
    )
}

fun exportMagnetsFromLibrary(library: List<DownloadEntry>): List<BackupMagnet> {
    val out = mutableListOf<BackupMagnet>()
    val seen = hashSetOf<String>()
    for (entry in library) {
        if (entry.isDeleting) continue
        val magnet = resolveMagnetUri(entry) ?: continue
        val key = (torrentInfoHash(entry) ?: infoHashFromMagnet(magnet) ?: continue).lowercase()
        if (!seen.add(key)) continue
        out += BackupMagnet(
            key = key,
            title = entry.title,
            magnet = magnet,
            directPlay = entry.directPlay,
            addedAt = entry.addedAt,
        )
    }
    return out
}

/**
 * Merges imported magnets into [existing] without overwriting or auto-starting any entry.
 * Returns the combined list and the number of newly added entries.
 */
fun mergeImportedMagnets(
    existing: List<DownloadEntry>,
    imported: List<BackupMagnet>,
    nowMs: Long = System.currentTimeMillis(),
): Pair<List<DownloadEntry>, Int> {
    val existingKeys = existing.map { it.key.lowercase() }.toHashSet()
    val additions = mutableListOf<DownloadEntry>()
    for (item in imported) {
        val normKey = item.key.lowercase()
        if (!existingKeys.add(normKey)) continue
        additions += DownloadEntry(
            key = normKey,
            title = item.title.ifBlank { normKey.take(12) },
            source = item.magnet,
            metadata = "",
            engineId = null,
            destination = "",
            files = emptyList(),
            selected = emptySet(),
            paused = true,
            addedAt = if (item.addedAt > 0L) item.addedAt else nowMs,
            lifecycleState = EntryLifecycleState.PAUSED,
            metadataReady = false,
            autoSelect = true,
            directPlay = item.directPlay,
        )
    }
    return Pair(existing + additions, additions.size)
}

fun readSettingsBackupFromContext(
    context: Context,
    ui: UiState,
    nowMs: Long = System.currentTimeMillis(),
): SettingsBackup {
    val trackPrefsMap = context.getSharedPreferences("trackPrefs", Context.MODE_PRIVATE)
        .all
        .mapNotNull { (k, v) -> if (v is String) k to v else null }
        .toMap()
    return SettingsBackup(
        version = SETTINGS_BACKUP_VERSION,
        exportedAt = nowMs,
        settings = BackupSettings(
            maxPeers = ui.maxPeers,
            ramCacheMiB = ui.ramCacheMiB,
            ramCacheAuto = ui.ramCacheAuto,
            seedingEnabled = ui.seedingEnabled,
            seedRatioMilli = ui.seedRatioMilli,
            seedTimeMinutes = ui.seedTimeMinutes,
            seedUploadKiB = ui.seedUploadKiB,
            seedWiFiOnly = ui.seedWiFiOnly,
            seedChargingOnly = ui.seedChargingOnly,
            darkTheme = ui.darkTheme,
            appTheme = ui.appTheme,
            homeLayout = ui.homeLayout,
            noLibrary = ui.noLibrary,
            dynamicColors = ui.dynamicColors,
            reducedEffects = ui.reducedEffects,
            directPlayDefault = ui.directPlayDefault,
            playbackMethod = ui.playbackMethod,
            antiDpiEnabled = ui.antiDpiEnabled,
            dnsMode = ui.dnsMode,
            dnsCustom = ui.dnsCustom,
            networkPolicy = ui.networkPolicy,
            idleDropMinutes = ui.idleDropMinutes,
            pauseOnLowBattery = ui.pauseOnLowBattery,
            downloadRateKiB = ui.downloadRateKiB,
            builtInPlayer = BuiltInPlayer.enabled(context),
            rememberBrightness = BuiltInPlayer.rememberBrightness(context),
            playerAspect = PlayerAspect.load(context),
            forceTvMode = TvMode.isForced(context),
        ),
        trackPrefs = if (ui.noLibrary) emptyMap() else trackPrefsMap,
        magnets = if (ui.noLibrary) emptyList() else exportMagnetsFromLibrary(ui.library),
    )
}

fun writeSettingsBackupToPrefs(context: Context, backup: SettingsBackup) {
    val s = backup.settings
    context.getSharedPreferences("settings", Context.MODE_PRIVATE).edit()
        .putInt("maxPeers", s.maxPeers)
        .putBoolean("peerDefaultsV2", true)
        .putInt("ramCacheMiB", s.ramCacheMiB)
        .putBoolean("ramCacheAuto", s.ramCacheAuto)
        .putBoolean("seedingEnabled", s.seedingEnabled)
        .putInt("seedRatioMilli", s.seedRatioMilli)
        .putInt("seedTimeMinutes", s.seedTimeMinutes)
        .putInt("seedUploadKiB", s.seedUploadKiB)
        .putBoolean("seedWiFiOnly", s.seedWiFiOnly)
        .putBoolean("seedChargingOnly", s.seedChargingOnly)
        .putBoolean("darkTheme", s.darkTheme)
        .putString("appTheme", s.appTheme.name)
        .putString("homeLayout", s.homeLayout.name)
        .putBoolean("noLibrary", s.noLibrary)
        .putBoolean("dynamicColors", s.dynamicColors)
        .putBoolean("reducedEffects", s.reducedEffects)
        .putBoolean("directPlayDefault", s.directPlayDefault)
        .putString("playbackMethod", s.playbackMethod.name)
        .putBoolean("antiDpiEnabled", s.antiDpiEnabled)
        .putString("trackerDnsMode", s.dnsMode.id)
        .putString("trackerDnsCustom", if (s.dnsMode.needsCustom) s.dnsCustom else "")
        .putString("networkPolicy", s.networkPolicy.name)
        .putInt("idleDropMinutes", s.idleDropMinutes)
        .putBoolean("pauseOnLowBattery", s.pauseOnLowBattery)
        .putInt("downloadRateKiB", s.downloadRateKiB)
        .putBoolean("builtInPlayer", s.builtInPlayer)
        .putBoolean("rememberBrightness", s.rememberBrightness)
        .putString("playerAspect", s.playerAspect.name)
        .apply()

    TvMode.setForced(context, s.forceTvMode)

    if (s.noLibrary) {
        TrackPrefs.clear(context)
    } else if (backup.trackPrefs.isNotEmpty()) {
        val tpEditor = context.getSharedPreferences("trackPrefs", Context.MODE_PRIVATE).edit()
        backup.trackPrefs.forEach { (k, v) -> tpEditor.putString(k, v) }
        tpEditor.apply()
    }
}

private fun JSONObject.strictOptInt(key: String, default: Int): Int {
    if (!has(key) || isNull(key)) return default
    val v = opt(key)
    return when (v) {
        is Int -> v
        is Long -> v.toInt()
        is Number -> if (v.toDouble() == v.toInt().toDouble()) v.toInt() else {
            throw SettingsBackupException("Invalid integer value for '$key'.")
        }
        else -> throw SettingsBackupException("Invalid integer value for '$key'.")
    }
}

private fun JSONObject.strictOptLong(key: String, default: Long): Long {
    if (!has(key) || isNull(key)) return default
    val v = opt(key)
    return when (v) {
        is Long -> v
        is Int -> v.toLong()
        is Number -> v.toLong()
        else -> throw SettingsBackupException("Invalid number value for '$key'.")
    }
}

private fun JSONObject.strictOptBoolean(key: String, default: Boolean): Boolean {
    if (!has(key) || isNull(key)) return default
    return opt(key) as? Boolean
        ?: throw SettingsBackupException("Invalid boolean value for '$key'.")
}

private fun JSONObject.strictOptString(key: String, default: String): String {
    if (!has(key) || isNull(key)) return default
    return opt(key) as? String
        ?: throw SettingsBackupException("Invalid string value for '$key'.")
}
