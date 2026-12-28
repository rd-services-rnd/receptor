package app.receptor.androidkit

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import receptor.core.FailureRecorder
import receptor.core.history.History
import receptor.core.history.HistoryEvent
import receptor.core.catchAndRecordFailure
import receptor.core.connection.NetworkChangeTracker
import receptor.core.connection.NetworkSignal
import receptor.core.runOrLetRecorderHandleFailure

fun defaultNetworkSignals(context: Context, recordFailure: FailureRecorder, history: History = History.None): Flow<NetworkSignal> = callbackFlow {
    val manager = context.getSystemService(ConnectivityManager::class.java)
    val tracker = NetworkChangeTracker()
    fun emit(signal: NetworkSignal) {
        if (signal != NetworkSignal.NONE) trySend(signal)
    }
    var previous: Pair<HistoryEvent.Network, Boolean>? = null
    var active: Network? = null
    fun record(capabilities: NetworkCapabilities?) {
        val network = when {
            capabilities == null -> HistoryEvent.Network.NONE
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> HistoryEvent.Network.VPN
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> HistoryEvent.Network.WIFI
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> HistoryEvent.Network.MOBILE
            else -> HistoryEvent.Network.OTHER
        }
        val working = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        if (previous == (network to working)) return
        previous = network to working
        history.record { HistoryEvent.NetworkChanged(it, network, working) }
    }
    val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            active = network
            emit(tracker.onAvailable(network.networkHandle))
        }
        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            if (network == active) record(networkCapabilities)
            emit(tracker.onCapabilitiesChanged(network.networkHandle, networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)))
        }
        override fun onLost(network: Network) {
            if (network == active) {
                active = null
                record(null)
            }
            emit(tracker.onLost(network.networkHandle))
        }
    }
    val registered = recordFailure.catchAndRecordFailure("Default network watch failed") {
        manager.registerDefaultNetworkCallback(callback)
    }.isSuccess
    awaitClose {
        if (registered) {
            recordFailure.runOrLetRecorderHandleFailure("Default network watch stop failed") {
                manager.unregisterNetworkCallback(callback)
            }
        }
    }
}
