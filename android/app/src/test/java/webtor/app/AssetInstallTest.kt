package webtor.app

import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AssetInstallTest {
    private fun withDir(block: (File) -> Unit) {
        val dir = Files.createTempDirectory("asset-install").toFile()
        try { block(dir) } finally { dir.deleteRecursively() }
    }

    @Test
    fun copiesMissingAssetAtomically() = withDir { dir ->
        val destination = File(dir, GEOIP_ASSET)
        val bytes = byteArrayOf(1, 2, 3, 4)
        assertTrue(installAsset(destination) { ByteArrayInputStream(bytes) })
        assertArrayEquals(bytes, destination.readBytes())
        assertFalse(File(dir, "$GEOIP_ASSET.tmp").exists())
    }

    @Test
    fun skipsExistingNonEmptyAsset() = withDir { dir ->
        val destination = File(dir, GEOIP_ASSET).apply { writeBytes(byteArrayOf(9)) }
        var opened = false
        assertFalse(installAsset(destination) { opened = true; ByteArrayInputStream(byteArrayOf(1)) })
        assertFalse(opened)
        assertArrayEquals(byteArrayOf(9), destination.readBytes())
    }

    @Test
    fun replacesEmptyAsset() = withDir { dir ->
        val destination = File(dir, GEOIP_ASSET).apply { createNewFile() }
        assertTrue(installAsset(destination) { ByteArrayInputStream(byteArrayOf(7, 7)) })
        assertEquals(2L, destination.length())
    }

    @Test
    fun failedCopyLeavesNoPartialFile() = withDir { dir ->
        val destination = File(dir, GEOIP_ASSET)
        try {
            installAsset(destination) { ByteArrayInputStream(ByteArray(0)) }
            fail("empty asset must not install")
        } catch (_: IllegalStateException) {
        }
        assertFalse(destination.exists())
        assertFalse(File(dir, "$GEOIP_ASSET.tmp").exists())
    }
}
