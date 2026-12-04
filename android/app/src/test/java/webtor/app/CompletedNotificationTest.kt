package webtor.app

import org.junit.Assert.assertEquals
import org.junit.Test

class CompletedNotificationTest {
    private fun entry(title: String) = DownloadEntry(
        key = "a".repeat(40), title = title, source = "", metadata = "", engineId = null,
        destination = "Downloads/Webtor", files = emptyList(), selected = emptySet(),
    )

    @Test
    fun privateTextNamesTheDownload() {
        assertEquals("Big Buck Bunny", PlayService.completedText(entry("  Big Buck Bunny ")))
    }

    @Test
    fun blankTitleFallsBackToRedactedText() {
        assertEquals(PlayService.COMPLETED_PUBLIC_TEXT, PlayService.completedText(entry(" ")))
        assertEquals("A download is ready", PlayService.COMPLETED_PUBLIC_TEXT)
    }
}
