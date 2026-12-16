package webtor.app

import java.io.ByteArrayInputStream
import java.io.File
import java.nio.charset.Charset
import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThaiSubtitleTest {
    private fun withDir(block: (File) -> Unit) {
        val dir = Files.createTempDirectory("thai-sub-test").toFile()
        try { block(dir) } finally { dir.deleteRecursively() }
    }

    @Test
    fun installsBundledSubfontAndUpgradesUnversionedInstall() = withDir { root ->
        val mpvDir = File(root, "mpv").apply { mkdirs() }
        val sysFonts = File(root, "sysfonts").apply { mkdirs() }
        File(mpvDir, "subfont.ttf").writeBytes(byteArrayOf(1, 2, 3))

        val bundled = byteArrayOf(9, 8, 7, 6)
        installSubtitleFonts(mpvDir, { ByteArrayInputStream(bundled) }, sysFonts)

        assertArrayEquals(bundled, File(mpvDir, "subfont.ttf").readBytes())
        assertEquals("2", File(mpvDir, "subfont.version").readText())

        var reopened = false
        installSubtitleFonts(mpvDir, { reopened = true; ByteArrayInputStream(byteArrayOf(5)) }, sysFonts)
        assertFalse(reopened)
    }

    @Test
    fun copiesSystemThaiFontsIntoMpvFontsDir() = withDir { root ->
        val mpvDir = File(root, "mpv")
        val sysFonts = File(root, "sysfonts").apply { mkdirs() }
        File(sysFonts, "NotoSansThai-Regular.ttf").writeBytes(byteArrayOf(10, 20))
        File(sysFonts, "NotoSerifThai-Bold.otf").writeBytes(byteArrayOf(30, 40, 50))
        File(sysFonts, "Roboto-Regular.ttf").writeBytes(byteArrayOf(99))

        installSubtitleFonts(mpvDir, { ByteArrayInputStream(byteArrayOf(1, 2)) }, sysFonts)

        val fontsDir = File(mpvDir, "fonts")
        assertTrue(File(fontsDir, "NotoSansThai-Regular.ttf").isFile)
        assertTrue(File(fontsDir, "NotoSerifThai-Bold.otf").isFile)
        assertFalse(File(fontsDir, "Roboto-Regular.ttf").exists())
    }

    @Test
    fun keepsValidUtf8ThaiSubtitlesUnchanged() {
        val utf8 = "1\n00:00:01,000 --> 00:00:02,000\nสวัสดีครับ\n".toByteArray(Charsets.UTF_8)
        assertArrayEquals(utf8, normalizeSubtitleBytes(utf8, "movie.th.srt", "en"))
    }

    @Test
    fun convertsLegacyTis620ThaiSubtitlesToUtf8() {
        val text = "1\n00:00:01,000 --> 00:00:02,000\nสวัสดีครับ\n"
        val tis620 = text.toByteArray(Charset.forName("windows-874"))
        val converted = normalizeSubtitleBytes(tis620, "movie.th.srt", "en")
        assertEquals(text, converted.toString(Charsets.UTF_8))

        val convertedByLocale = normalizeSubtitleBytes(tis620, "movie.srt", "th")
        assertEquals(text, convertedByLocale.toString(Charsets.UTF_8))
    }

    @Test
    fun leavesNonThaiLegacyBytesUntouched() {
        val latin1 = byteArrayOf(0xE9.toByte(), 0xE8.toByte(), 0x20, 0x41)
        assertArrayEquals(latin1, normalizeSubtitleBytes(latin1, "movie.fr.srt", "en"))
    }
}
