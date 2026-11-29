package webtor.app

/**
 * Soft swarm health for Add / Prepare / library cards.
 * Never blocks Watch; only shown once a peer count is known.
 */
enum class SwarmHealth {
    FAST,
    OK,
    SLOW,
}

/** Fast: ≥8 peers and ≥1 MB/s. Slow: <2 peers or <100 KB/s. Else OK. */
fun swarmHealth(peers: Int?, downloadBytesPerSec: Long?): SwarmHealth? {
    if (peers == null) return null
    val peerCount = peers.coerceAtLeast(0)
    val rate = downloadBytesPerSec?.coerceAtLeast(0L)
    if (peerCount < 2 || (rate != null && rate < 100_000L)) return SwarmHealth.SLOW
    if (peerCount >= 8 && rate != null && rate >= 1_000_000L) return SwarmHealth.FAST
    return SwarmHealth.OK
}

fun SwarmHealth.label(): String = when (this) {
    SwarmHealth.FAST -> "Fast"
    SwarmHealth.OK -> "OK"
    SwarmHealth.SLOW -> "Slow"
}

fun SwarmHealth.supporting(): String = when (this) {
    SwarmHealth.FAST -> "Strong swarm"
    SwarmHealth.OK -> "Swarm OK"
    SwarmHealth.SLOW -> "Weak swarm"
}

/** Library card / entry: peers from live status when known. */
fun DownloadEntry.swarmHealthOrNull(): SwarmHealth? {
    val status = liveStatus() ?: return null
    return swarmHealth(status.numPeers, liveDownloadSpeed())
}

/**
 * Prefetch / prepare draft: badge only after peers are known.
 * Still finding (not ready, 0 peers) → null so UI keeps stage text only.
 */
fun PrepareDraft.swarmHealthOrNull(): SwarmHealth? {
    val torrent = torrent ?: return null
    if (!torrent.ready && torrent.numPeers <= 0) return null
    return swarmHealth(torrent.numPeers, null)
}
