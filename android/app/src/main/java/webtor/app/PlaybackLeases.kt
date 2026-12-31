package webtor.app

import java.util.concurrent.atomic.AtomicBoolean

/** Each external proxy descriptor retains its own process lifetime lease. */
class PlaybackLeases(private val onChanged: () -> Unit = {}) {
    private val counts = mutableMapOf<String, Int>()

    fun activeKeys(): Set<String> = synchronized(counts) { counts.keys.toSet() }

    /** Built-in players on screen, and whether each is playing (here or on a TV). */
    private val players = mutableMapOf<Any, Boolean>()

    /** A lease outlives a pause, so the player says itself whether video is moving. */
    fun setPlaying(player: Any, playing: Boolean) {
        val changed = synchronized(players) { players.put(player, playing) != playing }
        if (changed) onChanged()
    }

    fun playerClosed(player: Any) {
        val changed = synchronized(players) { players.remove(player) != null }
        if (changed) onChanged()
    }

    fun isPlaying(): Boolean = synchronized(players) { players.values.any { it } }

    fun acquire(key: String): AutoCloseable {
        synchronized(counts) { counts[key] = (counts[key] ?: 0) + 1 }
        onChanged()
        val released = AtomicBoolean(false)
        return AutoCloseable {
            if (released.compareAndSet(false, true)) {
                synchronized(counts) {
                    val remaining = (counts[key] ?: 1) - 1
                    if (remaining == 0) counts.remove(key) else counts[key] = remaining
                }
                onChanged()
            }
        }
    }
}

/** Process-owned lease spans HTTP request gaps and Activity recreation. */
class HttpPlaybackLease(private val leases: PlaybackLeases) {
    private var launchedUri: String? = null
    private var lease: AutoCloseable? = null
    private var key: String? = null

    @Synchronized fun begin(uri: String, key: String) {
        val next = leases.acquire(key)
        lease?.close()
        lease = next
        launchedUri = uri
        this.key = key
    }

    /** The launched URI and torrent key while a lease is held. */
    @Synchronized fun active(): Pair<String, String>? {
        val uri = launchedUri ?: return null
        return if (lease == null) null else uri to (key ?: return null)
    }

    @Synchronized fun finish(uri: String?) {
        if (uri != null && uri == launchedUri) clear()
    }

    @Synchronized fun clear() {
        lease?.close()
        lease = null
        launchedUri = null
        key = null
    }
}
