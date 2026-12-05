package webtor.app

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsCatalogTest {
    private fun catalog(prefs: FakeSharedPreferences = FakeSharedPreferences()): Pair<SettingsCatalog, FakeSharedPreferences> =
        SettingsCatalog(prefs) to prefs

    @Test
    fun loadUsesPolicyDefaultsWhenEmpty() {
        val (cat, _) = catalog()
        val loaded = cat.load(UiState(), batteryPercent = 100, batteryCharging = true)
        val defaults = UiState()
        assertEquals(defaults.maxPeers, loaded.maxPeers)
        assertEquals(defaults.seedingEnabled, loaded.seedingEnabled)
        assertEquals(defaults.seedTimeMinutes, loaded.seedTimeMinutes)
        assertEquals(defaults.networkPolicy, loaded.networkPolicy)
        assertEquals(defaults.downloadRateKiB, loaded.downloadRateKiB)
        assertFalse(loaded.batteryPaused)
    }

    @Test
    fun loadClampsMaxPeersAndRam() {
        val prefs = FakeSharedPreferences()
        prefs.edit().putInt("maxPeers", 9999).putInt("ramCacheMiB", 1).apply()
        val cat = SettingsCatalog(prefs)
        val loaded = cat.load(UiState(), batteryPercent = -1, batteryCharging = false)
        assertEquals(Policy.settings.maxPeers.max, loaded.maxPeers)
        assertEquals(RAM_CACHE_STEPS_MIB.first(), loaded.ramCacheMiB)
    }

    @Test
    fun scrubRemovesRetiredExperimentKeys() {
        val prefs = FakeSharedPreferences()
        prefs.edit()
            .putBoolean("preloadStart", true)
            .putBoolean("playBoost", true)
            .putString("downloadQueueMode", "legacy")
            .apply()
        SettingsCatalog(prefs).scrubLegacyPrefs()
        assertFalse(prefs.contains("preloadStart"))
        assertFalse(prefs.contains("playBoost"))
        assertFalse(prefs.contains("downloadQueueMode"))
    }

    @Test
    fun persistNetworkPolicyAndSeedRatioRoundTrip() {
        val (cat, _) = catalog()
        cat.persistNetworkPolicy(TransferNetworkPolicy.WIFI_ONLY)
        assertEquals(TransferNetworkPolicy.WIFI_ONLY, cat.savedNetworkPolicy())
        val ratio = cat.persistSeedRatioMilli(2000, UiState().seedRatioMilli)
        assertEquals(2000, ratio)
        assertEquals(2000, cat.load(UiState(), -1, false).seedRatioMilli)
    }

    @Test
    fun migratePeerDefaultsWritesOnce() {
        val prefs = FakeSharedPreferences()
        prefs.edit().putInt("maxPeers", 42).apply()
        val cat = SettingsCatalog(prefs)
        cat.migratePeerDefaultsIfNeeded()
        assertEquals(Policy.settings.maxPeers.default, prefs.getInt("maxPeers", -1))
        assertTrue(prefs.getBoolean("peerDefaultsV2", false))
        prefs.edit().putInt("maxPeers", 99).apply()
        cat.migratePeerDefaultsIfNeeded()
        assertEquals(99, prefs.getInt("maxPeers", -1))
    }

    private class FakeSharedPreferences : SharedPreferences {
        private val data = mutableMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = HashMap(data)
        override fun getString(key: String?, defValue: String?): String? = data[key] as? String ?: defValue
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            @Suppress("UNCHECKED_CAST") (data[key] as? MutableSet<String>) ?: defValues
        override fun getInt(key: String?, defValue: Int): Int = data[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = data[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = data[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = data[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = data.containsKey(key)
        override fun edit(): SharedPreferences.Editor = EditorImpl(this)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

        private class EditorImpl(private val prefs: FakeSharedPreferences) : SharedPreferences.Editor {
            private val changes = mutableMapOf<String, Any?>()
            private var clear = false

            override fun putString(key: String?, value: String?): SharedPreferences.Editor = apply { key?.let { changes[it] = value } }
            override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor = apply { key?.let { changes[it] = values } }
            override fun putInt(key: String?, value: Int): SharedPreferences.Editor = apply { key?.let { changes[it] = value } }
            override fun putLong(key: String?, value: Long): SharedPreferences.Editor = apply { key?.let { changes[it] = value } }
            override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = apply { key?.let { changes[it] = value } }
            override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = apply { key?.let { changes[it] = value } }
            override fun remove(key: String?): SharedPreferences.Editor = apply { key?.let { changes[it] = this } }
            override fun clear(): SharedPreferences.Editor = apply { clear = true }
            override fun commit(): Boolean {
                if (clear) prefs.data.clear()
                for ((k, v) in changes) {
                    if (v === this) prefs.data.remove(k) else prefs.data[k] = v
                }
                return true
            }
            override fun apply() { commit() }
        }
    }
}
