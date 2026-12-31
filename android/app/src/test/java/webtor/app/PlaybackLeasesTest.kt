package webtor.app

import org.junit.Assert.*
import org.junit.Test

class PlaybackLeasesTest {
    @Test fun switchingVideosKeepsOtherOpenDescriptorsAlive() {
        val leases = PlaybackLeases()
        val first = leases.acquire("movie-one")
        val probe = leases.acquire("movie-one")
        val second = leases.acquire("movie-two")
        assertEquals(setOf("movie-one", "movie-two"), leases.activeKeys())
        first.close()
        first.close()
        assertEquals(setOf("movie-one", "movie-two"), leases.activeKeys())
        probe.close()
        assertEquals(setOf("movie-two"), leases.activeKeys())
        second.close()
        assertTrue(leases.activeKeys().isEmpty())
    }

    @Test
    fun pausedPlayerKeepsItsLeaseButIsNotPlaying() {
        var changes = 0
        val leases = PlaybackLeases { changes++ }
        val player = Any()
        leases.acquire("a").use {
            leases.setPlaying(player, true)
            assertTrue(leases.isPlaying())
            leases.setPlaying(player, false)
            leases.setPlaying(player, false)
            assertFalse(leases.isPlaying())
            assertEquals(setOf("a"), leases.activeKeys())
            assertEquals(3, changes) // acquire, play, pause: a repeat says nothing new
            leases.setPlaying(player, true)
            leases.playerClosed(player)
            assertFalse(leases.isPlaying())
        }
    }
}
