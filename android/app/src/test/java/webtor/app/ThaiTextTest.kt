package webtor.app

import org.junit.Assert.assertEquals
import org.junit.Test

class ThaiTextTest {
    @Test
    fun firstGraphemePreservesCombiningVowelAndToneMark() {
        assertEquals("กิ่", firstGrapheme("กิ่งก้านใบ"))
        assertEquals("น้ำ", firstGrapheme("น้ำใส.mkv"))
        assertEquals("", firstGrapheme(""))
    }

    @Test
    fun truncateGraphemesDoesNotSplitThaiClusters() {
        // "กิ่" is 3 UTF-16 Chars; 4 clusters = "กิ่กิ้กิ๊กิ๋" (12 Chars)
        val text = "กิ่กิ้กิ๊กิ๋กิ่กิ้"
        assertEquals("กิ่กิ้กิ๊…", truncateGraphemes(text, 4))
        assertEquals(text, truncateGraphemes(text, 6))
    }

    @Test
    fun shortFileLabelPreservesThaiCombiningMarks() {
        val label = shortFileLabel("โฟลเดอร์/กิ่กิ้กิ๊กิ๋กิ่กิ้กิ๊กิ๋กิ่กิ้กิ๊.mkv", maxLen = 6)
        assertEquals("กิ่กิ้กิ๊กิ๋กิ่…", label)
    }

    @Test
    fun takeGraphemesRespectsUtf8ByteLimitWithoutSplittingClusters() {
        // Each "กิ่" is 1 grapheme cluster = 3 Thai code points = 9 UTF-8 bytes.
        val text = "กิ่".repeat(40)
        val clipped = takeGraphemes(text, maxGraphemes = 70, maxUtf8Bytes = 200)
        assertEquals("กิ่".repeat(22), clipped)
        assert(clipped.toByteArray(Charsets.UTF_8).size <= 200)
    }
}
