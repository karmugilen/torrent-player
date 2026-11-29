package webtor.app

import android.content.SharedPreferences

/**
 * Settings prefs locality module (sibling to [LibraryCatalog]).
 *
 * Owns load/clamp/persist and retired-key scrub for user settings.
 * [LibrarySession] stays the adapter: UiState flow, EngineSettingsPlan posts,
 * device monitors, and Anti-DPI / idle-drop engine calls.
 */
class SettingsCatalog(
    private val prefs: SharedPreferences,
) {
    /** Same prefs file; Session may store operational keys (e.g. serviceSuppressed). */
    val preferences: SharedPreferences get() = prefs

    /**
     * Clamped settings fields loaded from prefs for merging into [UiState].
     * Does not include library / screen / ephemeral UI.
     */
    data class Loaded(
        val maxPeers: Int,
        val ramCacheMiB: Int,
        val ramCacheAuto: Boolean,
        val seedingEnabled: Boolean,
        val seedRatioMilli: Int,
        val seedTimeMinutes: Int,
        val seedUploadKiB: Int,
        val seedWiFiOnly: Boolean,
        val seedChargingOnly: Boolean,
        val darkTheme: Boolean,
        val appTheme: AppTheme,
        val homeLayout: HomeLayout,
        val dynamicColors: Boolean,
        val reducedEffects: Boolean,
        val directPlayDefault: Boolean,
        val playbackMethod: PlaybackMethod,
        val antiDpiEnabled: Boolean,
        val networkPolicy: TransferNetworkPolicy,
        val idleDropMinutes: Int,
        val pauseOnLowBattery: Boolean,
        val batteryPaused: Boolean,
        val downloadRateKiB: Int,
    )

    fun migratePeerDefaultsIfNeeded() {
        if (prefs.getBoolean("peerDefaultsV2", false)) return
        prefs.edit()
            .putInt("maxPeers", Policy.settings.maxPeers.default)
            .putBoolean("peerDefaultsV2", true)
            .apply()
    }

    fun scrubLegacyPrefs() {
        prefs.edit().also { editor ->
            editor.remove("playerPackage").remove("playerActivity")
            editor.remove("downloadRateBytesSec").remove("uploadRateBytesSec")
            editor.remove("nativeEngine")
            RETIRED_EXPERIMENT_PREF_KEYS.forEach(editor::remove)
            LEGACY_DOWNLOAD_QUEUE_PREF_KEYS.forEach(editor::remove)
        }.apply()
    }

    fun load(defaults: UiState = UiState(), batteryPercent: Int, batteryCharging: Boolean): Loaded {
        val pauseOnLowBattery = prefs.getBoolean("pauseOnLowBattery", defaults.pauseOnLowBattery)
        return Loaded(
            maxPeers = prefs.getInt("maxPeers", defaults.maxPeers)
                .coerceIn(Policy.settings.maxPeers.min, Policy.settings.maxPeers.max),
            ramCacheMiB = prefs.getInt("ramCacheMiB", defaults.ramCacheMiB)
                .coerceIn(RAM_CACHE_STEPS_MIB.first(), RAM_CACHE_STEPS_MIB.last()),
            ramCacheAuto = prefs.getBoolean("ramCacheAuto", !prefs.contains("ramCacheMiB")),
            seedingEnabled = prefs.getBoolean("seedingEnabled", defaults.seedingEnabled),
            seedRatioMilli = coerceSeedRatioMilli(
                prefs.getInt("seedRatioMilli", defaults.seedRatioMilli),
                defaults.seedRatioMilli,
            ),
            seedTimeMinutes = coerceSeedTimeMinutes(
                prefs.getInt("seedTimeMinutes", defaults.seedTimeMinutes),
                defaults.seedTimeMinutes,
            ),
            seedUploadKiB = prefs.getInt("seedUploadKiB", defaults.seedUploadKiB)
                .coerceIn(Policy.settings.seedUploadKiB.min, Policy.settings.seedUploadKiB.max),
            seedWiFiOnly = prefs.getBoolean("seedWiFiOnly", defaults.seedWiFiOnly),
            seedChargingOnly = prefs.getBoolean("seedChargingOnly", defaults.seedChargingOnly),
            darkTheme = prefs.getBoolean("darkTheme", defaults.darkTheme),
            appTheme = parseSavedTheme(prefs.getString("appTheme", defaults.appTheme.name)),
            homeLayout = parseSavedHomeLayout(prefs.getString("homeLayout", defaults.homeLayout.name)),
            dynamicColors = prefs.getBoolean("dynamicColors", defaults.dynamicColors),
            reducedEffects = prefs.getBoolean("reducedEffects", defaults.reducedEffects),
            directPlayDefault = prefs.getBoolean("directPlayDefault", defaults.directPlayDefault),
            playbackMethod = PlaybackMethod.entries.firstOrNull {
                it.name == prefs.getString("playbackMethod", defaults.playbackMethod.name)
            } ?: defaults.playbackMethod,
            antiDpiEnabled = prefs.getBoolean("antiDpiEnabled", defaults.antiDpiEnabled),
            networkPolicy = savedNetworkPolicy(),
            idleDropMinutes = prefs.getInt("idleDropMinutes", defaults.idleDropMinutes)
                .coerceIn(Policy.settings.idleDropMinutes.min, Policy.settings.idleDropMinutes.max),
            pauseOnLowBattery = pauseOnLowBattery,
            batteryPaused = pauseOnLowBattery &&
                batteryPercent in 0..Policy.settings.pauseOnLowBattery.batteryPercent &&
                !batteryCharging,
            downloadRateKiB = savedDownloadRateKiB(),
        )
    }

    fun savedNetworkPolicy(): TransferNetworkPolicy = prefs
        .getString("networkPolicy", Policy.settings.networkPolicy.default)
        ?.let { name -> TransferNetworkPolicy.entries.find { it.name == name } }
        ?: TransferNetworkPolicy.valueOf(Policy.settings.networkPolicy.default)

    fun savedDownloadRateKiB(): Int {
        val value = prefs.getInt("downloadRateKiB", Policy.settings.downloadRateKiB.default)
        return if (value in Policy.settings.downloadRateKiB.options) value
        else Policy.settings.downloadRateKiB.default
    }

    fun persistDarkTheme(dark: Boolean) {
        prefs.edit().putBoolean("darkTheme", dark).apply()
    }

    fun persistDynamicColors(enabled: Boolean) {
        prefs.edit().putBoolean("dynamicColors", enabled).apply()
    }

    fun persistAppTheme(theme: AppTheme) {
        prefs.edit().putString("appTheme", theme.name).apply()
    }

    fun persistHomeLayout(layout: HomeLayout) {
        prefs.edit().putString("homeLayout", layout.name).apply()
    }

    fun persistReducedEffects(enabled: Boolean) {
        prefs.edit().putBoolean("reducedEffects", enabled).apply()
    }

    fun persistAntiDpi(enabled: Boolean) {
        prefs.edit().putBoolean("antiDpiEnabled", enabled).apply()
    }

    fun persistNetworkPolicy(policy: TransferNetworkPolicy) {
        prefs.edit().putString("networkPolicy", policy.name).apply()
    }

    fun persistIdleDropMinutes(minutes: Int): Int {
        val value = minutes.coerceIn(0, 240)
        prefs.edit().putInt("idleDropMinutes", value).apply()
        return value
    }

    fun persistPauseOnLowBattery(enabled: Boolean) {
        prefs.edit().putBoolean("pauseOnLowBattery", enabled).apply()
    }

    fun persistDownloadRateKiB(value: Int): Boolean {
        if (value !in Policy.settings.downloadRateKiB.options) return false
        prefs.edit().putInt("downloadRateKiB", value).apply()
        return true
    }

    fun persistMaxPeers(value: Int): Int {
        val n = value.coerceIn(8, 500)
        prefs.edit().putInt("maxPeers", n).apply()
        return n
    }

    fun persistRamCacheMiB(applied: Int) {
        prefs.edit().putInt("ramCacheMiB", applied).putBoolean("ramCacheAuto", false).apply()
    }

    fun persistAutoRamCache() {
        prefs.edit().putBoolean("ramCacheAuto", true).apply()
    }

    fun persistSeedingEnabled(value: Boolean) {
        prefs.edit().putBoolean("seedingEnabled", value).apply()
    }

    fun persistSeedRatioMilli(value: Int, current: Int): Int {
        val ratio = coerceSeedRatioMilli(value, current)
        prefs.edit().putInt("seedRatioMilli", ratio).apply()
        return ratio
    }

    fun persistSeedTimeMinutes(value: Int, current: Int): Int {
        val minutes = coerceSeedTimeMinutes(value, current)
        prefs.edit().putInt("seedTimeMinutes", minutes).apply()
        return minutes
    }

    fun persistSeedUploadKiB(value: Int) {
        prefs.edit().putInt("seedUploadKiB", value).apply()
    }

    fun persistSeedWiFiOnly(value: Boolean) {
        prefs.edit().putBoolean("seedWiFiOnly", value).apply()
    }

    fun persistSeedChargingOnly(value: Boolean) {
        prefs.edit().putBoolean("seedChargingOnly", value).apply()
    }

    fun persistDirectPlayDefault(enabled: Boolean) {
        prefs.edit().putBoolean("directPlayDefault", enabled).apply()
    }

    fun persistPlaybackMethod(method: PlaybackMethod) {
        prefs.edit().putString("playbackMethod", method.name).apply()
    }
}
