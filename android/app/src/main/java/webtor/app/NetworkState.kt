package webtor.app

/** Platform-independent ordering and deduplication of default-network events. */
data class NetworkSnapshot(
    val connected: Boolean = false,
    val wifi: Boolean = false,
    val metered: Boolean = true,
    val generation: Long = 0,
)

/**
 * The addresses of one network. [usable] leaves out deprecated ones: IPv6 privacy
 * rotation keeps an old address for a while but opens nothing new on it.
 */
data class LinkAddresses(val all: Set<String>, val usable: Set<String> = all)

class DefaultNetworkState {
    private var network: Long? = null
    private var usable = false
    private var blocked = false
    private var wifi = false
    private var metered = true
    private var links: LinkAddresses? = null
    private var transports: Set<Int>? = null
    /** Counts the changes on one network that break its open connections. */
    private var routeEpoch = 0
    private var publishedRoute: Pair<Long, Int>? = null
    var snapshot = NetworkSnapshot()
        private set

    fun available(id: Long): NetworkSnapshot {
        if (network != id) {
            network = id
            usable = false
            blocked = false
            wifi = false
            metered = true
            links = null
            transports = null
        }
        return publish()
    }

    fun capabilities(id: Long, validated: Boolean, wifi: Boolean, metered: Boolean, transports: Set<Int> = emptySet()): NetworkSnapshot {
        if (network != id) return snapshot
        if (this.transports != null && this.transports != transports) routeEpoch++
        this.transports = transports
        usable = validated
        this.wifi = wifi
        this.metered = metered
        return publish()
    }

    fun hasLinks(id: Long): Boolean = network == id && links != null

    /**
     * Only an address that was in use and is now gone breaks connections. New addresses,
     * DNS servers and routes leave the open ones alone, so they are not a route change.
     */
    fun links(id: Long, next: LinkAddresses): NetworkSnapshot {
        if (network != id) return snapshot
        if (links?.usable.orEmpty().any { it !in next.all }) routeEpoch++
        links = next
        return publish()
    }

    fun blocked(id: Long, value: Boolean): NetworkSnapshot {
        if (network != id) return snapshot
        blocked = value
        return publish()
    }

    fun lost(id: Long): NetworkSnapshot {
        if (network != id) return snapshot
        network = null
        usable = false
        links = null
        transports = null
        return publish()
    }

    private fun publish(): NetworkSnapshot {
        val connected = network != null && usable && !blocked
        val route = if (connected) network!! to routeEpoch else null
        val generation = snapshot.generation + if (publishedRoute != route) 1 else 0
        publishedRoute = route
        snapshot = NetworkSnapshot(connected, wifi, metered, generation)
        return snapshot
    }
}

/**
 * Android reports link changes in bursts, and an address can drop and return within one:
 * the first report of a network counts at once, later ones settle for a moment and only
 * the newest is used.
 */
internal class LinkSettler(
    private val state: DefaultNetworkState,
    private val schedule: (() -> Unit) -> Unit,
    private val publish: (NetworkSnapshot) -> Unit,
) {
    private var pending: Pair<Long, LinkAddresses>? = null

    fun offer(id: Long, links: LinkAddresses) {
        if (!state.hasLinks(id)) { pending = null; publish(state.links(id, links)); return }
        val armed = pending != null
        pending = id to links
        if (!armed) schedule {
            val latest = pending
            pending = null
            // A network that is no longer the default is ignored by the state.
            latest?.let { (network, value) -> publish(state.links(network, value)) }
        }
    }
}
