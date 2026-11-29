package webtor.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import webtor.core.TorrentStatus

class SwarmHealthTest {
    @Test
    fun fastNeedsPeersAndSpeed() {
        assertEquals(SwarmHealth.FAST, swarmHealth(8, 1_000_000L))
        assertEquals(SwarmHealth.OK, swarmHealth(8, null))
        assertEquals(SwarmHealth.OK, swarmHealth(8, 500_000L))
        assertEquals(SwarmHealth.OK, swarmHealth(5, 2_000_000L))
    }

    @Test
    fun slowFromFewPeersOrLowSpeed() {
        assertEquals(SwarmHealth.SLOW, swarmHealth(1, 5_000_000L))
        assertEquals(SwarmHealth.SLOW, swarmHealth(0, null))
        assertEquals(SwarmHealth.SLOW, swarmHealth(10, 50_000L))
    }

    @Test
    fun nullPeersMeansNoBadge() {
        assertNull(swarmHealth(null, 2_000_000L))
    }

    @Test
    fun draftHidesBadgeWhileStillFinding() {
        val finding = PrepareDraft(
            engineId = "e1",
            source = "magnet:?xt=urn:btih:abc",
            torrent = status(ready = false, peers = 0),
            selected = emptySet(),
        )
        assertNull(finding.swarmHealthOrNull())

        val connecting = finding.copy(torrent = status(ready = false, peers = 3))
        assertEquals(SwarmHealth.OK, connecting.swarmHealthOrNull())

        val readySlow = finding.copy(torrent = status(ready = true, peers = 0))
        assertEquals(SwarmHealth.SLOW, readySlow.swarmHealthOrNull())
    }

    private fun status(ready: Boolean, peers: Int) = TorrentStatus(
        "e1", null, "t", null, ready, false, false, 0.0, 0, 0, peers, 1, 0, 0, emptyList(),
    )
}
