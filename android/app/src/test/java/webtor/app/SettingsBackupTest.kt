package webtor.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SettingsBackupTest {

    private val sampleHashA = "0123456789abcdef0123456789abcdef01234567"
    private val sampleHashB = "fedcba9876543210fedcba9876543210fedcba98"

    @Test
    fun roundTripPreservesSettingsTrackPrefsAndMagnets() {
        val original = SettingsBackup(
            version = SETTINGS_BACKUP_VERSION,
            exportedAt = 1_797_836_881_000L,
            settings = BackupSettings(
                maxPeers = 120,
                ramCacheMiB = 192,
                ramCacheAuto = false,
                seedingEnabled = false,
                seedRatioMilli = 2000,
                seedTimeMinutes = 120,
                seedUploadKiB = 512,
                seedWiFiOnly = false,
                seedChargingOnly = true,
                darkTheme = false,
                appTheme = AppTheme.RETRO,
                homeLayout = HomeLayout.Small,
                noLibrary = true,
                dynamicColors = false,
                reducedEffects = true,
                directPlayDefault = false,
                playbackMethod = PlaybackMethod.HTTP,
                antiDpiEnabled = true,
                dnsMode = TrackerDnsMode.CustomDoh,
                dnsCustom = "https://dns.example/dns-query",
                networkPolicy = TransferNetworkPolicy.WIFI_ONLY,
                idleDropMinutes = 15,
                pauseOnLowBattery = false,
                downloadRateKiB = 2048,
                builtInPlayer = false,
                rememberBrightness = true,
                playerAspect = PlayerAspect.R16_9,
                forceTvMode = true,
            ),
            trackPrefs = mapOf("show:audio" to "ja\u0001Japanese\u00010", "show:sub" to "off"),
            magnets = listOf(
                BackupMagnet(
                    key = sampleHashA,
                    title = "Sample Show",
                    magnet = "magnet:?xt=urn:btih:$sampleHashA&dn=Sample+Show",
                    directPlay = true,
                    addedAt = 1_700_000_000_000L,
                ),
            ),
        )

        val encoded = encodeSettingsBackup(original)
        val decoded = decodeSettingsBackup(encoded)
        assertEquals(original, decoded)
    }

    @Test
    fun partialOlderBackupFillsDefaultsForMissingSettings() {
        val raw = """
            {
              "app": "webtor",
              "version": 1,
              "settings": {
                "darkTheme": false,
                "maxPeers": 42
              }
            }
        """.trimIndent()

        val decoded = decodeSettingsBackup(raw)
        val defaults = BackupSettings()
        assertFalse(decoded.settings.darkTheme)
        assertEquals(42, decoded.settings.maxPeers)
        assertEquals(defaults.appTheme, decoded.settings.appTheme)
        assertEquals(defaults.ramCacheAuto, decoded.settings.ramCacheAuto)
        assertEquals(defaults.seedingEnabled, decoded.settings.seedingEnabled)
        assertFalse(decoded.settings.noLibrary)
        assertTrue(decoded.magnets.isEmpty())
        assertTrue(decoded.trackPrefs.isEmpty())
    }

    @Test
    fun outOfRangeValuesAndUnknownEnumsClampOrFallbackSafely() {
        val raw = """
            {
              "version": 1,
              "settings": {
                "maxPeers": 99999,
                "ramCacheMiB": 1,
                "idleDropMinutes": -50,
                "downloadRateKiB": -10,
                "appTheme": "FUTURE_THEME",
                "homeLayout": "FUTURE_LAYOUT",
                "networkPolicy": "FUTURE_POLICY",
                "playerAspect": "FUTURE_ASPECT"
              }
            }
        """.trimIndent()

        val decoded = decodeSettingsBackup(raw)
        val defaults = BackupSettings()
        assertEquals(Policy.settings.maxPeers.max, decoded.settings.maxPeers)
        assertEquals(RAM_CACHE_STEPS_MIB.first(), decoded.settings.ramCacheMiB)
        assertEquals(Policy.settings.idleDropMinutes.min, decoded.settings.idleDropMinutes)
        assertEquals(0, decoded.settings.downloadRateKiB)
        assertEquals(defaults.appTheme, decoded.settings.appTheme)
        assertEquals(defaults.homeLayout, decoded.settings.homeLayout)
        assertEquals(defaults.networkPolicy, decoded.settings.networkPolicy)
        assertEquals(defaults.playerAspect, decoded.settings.playerAspect)
    }

    @Test
    fun rejectsUnsupportedFutureVersion() {
        assertRejects("""{"app":"webtor","version":99,"settings":{}}""", "Unsupported backup version 99")
    }

    @Test
    fun rejectsMalformedOrUnrelatedFiles() {
        assertRejects("", "empty")
        assertRejects("not json at all", "not valid JSON")
        assertRejects("""{"hello":"world"}""", "format version")
        assertRejects("""{"version":1,"foo":"bar"}""", "Not a Torrent Player backup")
        assertRejects("""{"app":"other-app","version":1,"settings":{}}""", "Not a Torrent Player backup")
    }

    @Test
    fun rejectsWrongFieldTypesAndInvalidMagnets() {
        assertRejects("""{"version":1,"settings":{"maxPeers":"lots"}}""", "maxPeers")
        assertRejects("""{"version":1,"settings":{"darkTheme":"yes"}}""", "darkTheme")
        assertRejects("""{"version":1,"magnets":[{"magnet":"https://example.com/file.torrent"}]}""", "not a valid magnet")
        assertRejects("""{"version":1,"magnets":[{"magnet":"magnet:?dn=NoHash"}]}""", "no valid infohash")
    }

    @Test
    fun mergeImportedMagnetsSkipsDuplicatesAndAddsPausedEntries() {
        val existing = listOf(
            DownloadEntry(
                key = sampleHashA.uppercase(),
                title = "Already Here",
                source = "magnet:?xt=urn:btih:$sampleHashA",
                metadata = "",
                engineId = "eng-1",
                destination = "",
                files = emptyList(),
                selected = emptySet(),
                paused = false,
            ),
        )
        val imported = listOf(
            BackupMagnet(
                key = sampleHashA,
                title = "Duplicate",
                magnet = "magnet:?xt=urn:btih:$sampleHashA",
                directPlay = true,
                addedAt = 100L,
            ),
            BackupMagnet(
                key = sampleHashB,
                title = "New Show",
                magnet = "magnet:?xt=urn:btih:$sampleHashB&dn=New+Show",
                directPlay = true,
                addedAt = 200L,
            ),
        )

        val (merged, addedCount) = mergeImportedMagnets(existing, imported)
        assertEquals(1, addedCount)
        assertEquals(2, merged.size)
        assertEquals("Already Here", merged[0].title)
        assertFalse(merged[0].paused)
        assertEquals(sampleHashB, merged[1].key)
        assertEquals("New Show", merged[1].title)
        assertTrue(merged[1].paused)
        assertFalse(merged[1].metadataReady)
        assertEquals(EntryLifecycleState.PAUSED, merged[1].lifecycleState)
    }

    private fun assertRejects(raw: String, expectedSubstring: String) {
        try {
            decodeSettingsBackup(raw)
            fail("Expected SettingsBackupException containing '$expectedSubstring'")
        } catch (e: SettingsBackupException) {
            assertTrue(
                "Expected '${e.message}' to contain '$expectedSubstring'",
                e.message?.contains(expectedSubstring, ignoreCase = true) == true,
            )
        }
    }
}
