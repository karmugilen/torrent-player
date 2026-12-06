package webtor.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalPlaybackIdleTest {
    @Test fun releasesOnlyAfterNoReaderForTheWholeWindow() {
        val idle = ExternalPlaybackIdle(idleMs = 100)
        assertFalse(idle.shouldRelease("a", 0, 0))
        assertFalse(idle.shouldRelease("a", 0, 99))
        assertTrue(idle.shouldRelease("a", 0, 100))
    }

    @Test fun aReaderOrUnknownCountRestartsTheWindow() {
        val idle = ExternalPlaybackIdle(idleMs = 100)
        assertFalse(idle.shouldRelease("a", 0, 0))
        assertFalse(idle.shouldRelease("a", 1, 50)) // seek reopened a reader
        assertFalse(idle.shouldRelease("a", 0, 60))
        assertFalse(idle.shouldRelease("a", null, 150)) // engine busy: keep
        assertFalse(idle.shouldRelease("a", 0, 160))
        assertTrue(idle.shouldRelease("a", 0, 260))
    }

    @Test fun aNewVideoStartsAFreshWindow() {
        val idle = ExternalPlaybackIdle(idleMs = 100)
        assertFalse(idle.shouldRelease("a", 0, 0))
        assertFalse(idle.shouldRelease("b", 0, 90))
        assertFalse(idle.shouldRelease("b", 0, 150))
        assertTrue(idle.shouldRelease("b", 0, 190))
    }
}
