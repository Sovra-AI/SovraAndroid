/*
 * Proactive OS network-change monitor. Debounces rapid Wi-Fi/cellular/VPN transitions
 * so the shared Iroh endpoint refreshes sockets immediately instead of waiting out a
 * stalled request or reconnect backoff.
 */
package ai.sovra.remote.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class NetworkMonitor(
    context: Context,
    private val scope: CoroutineScope,
    private val debounceMs: Long = DEFAULT_DEBOUNCE_MS,
    private val onNetworkChanged: suspend () -> Unit,
) {
    private val manager = runCatching {
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    }.getOrNull()

    private val lock = Any()
    private var started = false
    private var seenInitial = false
    private var lastNetwork: String? = null
    private var lastAddresses: String? = null
    private var pending: Job? = null

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            handleChange(network = network.toString(), addresses = null, updateAddresses = false)
        }

        override fun onLost(network: Network) {
            handleChange(network = null, addresses = null, updateAddresses = true)
        }

        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
            val addrs = linkProperties.linkAddresses
                .mapNotNull { it.address?.hostAddress }
                .sorted()
                .joinToString(",")
            handleChange(network = network.toString(), addresses = addrs, updateAddresses = true)
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            val transport = listOf(
                NetworkCapabilities.TRANSPORT_WIFI to "wifi",
                NetworkCapabilities.TRANSPORT_CELLULAR to "cell",
                NetworkCapabilities.TRANSPORT_ETHERNET to "eth",
                NetworkCapabilities.TRANSPORT_VPN to "vpn",
            ).filter { (cap, _) -> networkCapabilities.hasTransport(cap) }.joinToString(",") { it.second }
            handleChange(network = "${network}:$transport", addresses = null, updateAddresses = false)
        }
    }

    fun start() {
        val connectivity = manager ?: return
        synchronized(lock) {
            if (started) return
            started = true
        }
        val registered = runCatching { connectivity.registerDefaultNetworkCallback(callback) }.isSuccess
        if (!registered) {
            synchronized(lock) { started = false }
        }
    }

    fun stop() {
        val connectivity = manager ?: return
        val wasStarted = synchronized(lock) {
            val active = started
            started = false
            pending?.cancel()
            pending = null
            active
        }
        if (wasStarted) {
            runCatching { connectivity.unregisterNetworkCallback(callback) }
        }
    }

    private fun handleChange(network: String?, addresses: String?, updateAddresses: Boolean) {
        val shouldSchedule = synchronized(lock) {
            if (!started) return
            val nextNetwork = network
            val nextAddresses = if (updateAddresses) addresses else lastAddresses
            if (!seenInitial) {
                seenInitial = true
                lastNetwork = nextNetwork
                lastAddresses = nextAddresses
                return@synchronized false
            }
            if (nextNetwork == lastNetwork && nextAddresses == lastAddresses) {
                return@synchronized false
            }
            lastNetwork = nextNetwork
            lastAddresses = nextAddresses
            true
        }
        if (!shouldSchedule) return
        synchronized(lock) {
            pending?.cancel()
            pending = scope.launch {
                delay(debounceMs)
                onNetworkChanged()
            }
        }
    }

    companion object {
        const val DEFAULT_DEBOUNCE_MS = 300L
    }
}
