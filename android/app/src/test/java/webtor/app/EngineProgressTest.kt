package webtor.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import webtor.core.TorrentFile

class EngineProgressTest {
    @Test
    fun progressFollowsTheFileIndexAndStaysWithinTheFile() {
        val saved = listOf(3, 1, 7).map { SavedFile(it, "e$it.mp4", "e$it.mp4", 1000, progress = 0.1) }
        val engine = listOf(1, 3).map { TorrentFile(it, "e$it", "e$it", 1000, it / 10.0, "video", verifiedBytes = it * 500L) }
        val merged = withEngineProgress(saved, engine.associateBy { it.index })
        assertEquals(listOf(0.3, 0.1, 0.1), merged.map { it.progress })
        assertEquals(listOf(1000L, 500L), merged.take(2).map { it.verifiedBytes })
        assertSame(saved[2], merged[2]) // not listed by the engine: kept as it was
    }
}
