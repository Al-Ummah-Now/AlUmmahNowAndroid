package net.alummahnow.core.bridge.studio.core

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import net.alummahnow.core.Connectivity
import net.alummahnow.core.NetworkState

/** aun-core's connectivity adapter (Wi-Fi-only uploads and offline waiting). */
class AndroidConnectivity(
    context: Context,
    private val transfersAllowed: () -> Boolean = { true }
) : Connectivity {
    private val cm = context.applicationContext.getSystemService(ConnectivityManager::class.java)

    override fun current(): NetworkState {
        val caps = cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        // The native engine checks this before running and before sending each upload chunk.
        val online = transfersAllowed() && caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        val metered = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) != true
        return NetworkState(online = online, metered = metered)
    }
}

/**
 * Tells what the default network does: [onMoved] when it became another one (Wi-Fi to mobile data), whose old
 * connections are dead, and [onBack] when the internet works again on it.
 */
internal class DefaultNetworkWatch(private val onMoved: () -> Unit, private val onBack: () -> Unit) :
    ConnectivityManager.NetworkCallback() {
    private var network: Network? = null
    private var works = false

    override fun onAvailable(network: Network) {
        val moved = this.network != null && this.network != network
        this.network = network
        if (moved) {
            works = false
            onMoved()
        }
    }

    override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
        val now = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        val back = now && !works
        works = now
        if (back) onBack()
    }

    override fun onLost(network: Network) {
        // The last network stays remembered: what comes next is another one, and the old connections are dead.
        works = false
    }

    /** Runs [block] while the default network is watched. */
    suspend fun <T> during(context: Context, block: suspend () -> T): T {
        val cm = context.applicationContext.getSystemService(ConnectivityManager::class.java) ?: return block()
        val watched = runCatching { cm.registerDefaultNetworkCallback(this) }.isSuccess
        try {
            return block()
        } finally {
            if (watched) runCatching { cm.unregisterNetworkCallback(this) }
        }
    }
}
