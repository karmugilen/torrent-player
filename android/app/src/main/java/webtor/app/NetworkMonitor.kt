package webtor.app

import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.system.OsConstants

/** Process-owned callback; Android delivers capabilities after onAvailable. */
class NetworkMonitor(
    private val manager: ConnectivityManager,
    private val onChange: (NetworkSnapshot) -> Unit,
) : ConnectivityManager.NetworkCallback() {
    private val state = DefaultNetworkState()
    private val handler = Handler(Looper.getMainLooper())
    private val links = LinkSettler(state, { handler.postDelayed(it, LINK_SETTLE_MS) }, ::publish)
    private var published: NetworkSnapshot? = null

    fun start() {
        publish(state.snapshot)
        manager.registerDefaultNetworkCallback(this, handler)
    }

    override fun onAvailable(network: Network) = publish(state.available(network.networkHandle))

    override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = publish(
        state.capabilities(
            network.networkHandle,
            validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
            wifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET),
            metered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED),
            transports = TRANSPORTS.filter(caps::hasTransport).toSet(),
        ),
    )

    override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) {
        // Link-local addresses carry no internet traffic.
        val addresses = properties.linkAddresses.filterNot { it.address.isLinkLocalAddress }
        links.offer(network.networkHandle, LinkAddresses(
            all = addresses.map { it.address.hostAddress.orEmpty() }.toSet(),
            usable = addresses.filter { it.flags and OsConstants.IFA_F_DEPRECATED == 0 }
                .map { it.address.hostAddress.orEmpty() }.toSet(),
        ))
    }

    override fun onBlockedStatusChanged(network: Network, blocked: Boolean) =
        publish(state.blocked(network.networkHandle, blocked))

    override fun onLost(network: Network) = publish(state.lost(network.networkHandle))

    private fun publish(snapshot: NetworkSnapshot) {
        if (published == snapshot) return
        published = snapshot
        onChange(snapshot)
    }

    private companion object {
        const val LINK_SETTLE_MS = 2_000L
        val TRANSPORTS = listOf(
            NetworkCapabilities.TRANSPORT_CELLULAR, NetworkCapabilities.TRANSPORT_WIFI,
            NetworkCapabilities.TRANSPORT_ETHERNET, NetworkCapabilities.TRANSPORT_VPN,
        )
    }
}
