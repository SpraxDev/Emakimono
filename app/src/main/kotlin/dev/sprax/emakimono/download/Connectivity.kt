package dev.sprax.emakimono.download

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.stateIn

fun onlineState(context: Context, scope: CoroutineScope): StateFlow<Boolean> = defaultNetworkState(context, scope, ::isOnline)

fun unmeteredState(context: Context, scope: CoroutineScope): StateFlow<Boolean> = defaultNetworkState(context, scope, ::isUnmetered)

private fun defaultNetworkState(
    context: Context,
    scope: CoroutineScope,
    holds: (NetworkCapabilities?) -> Boolean,
): StateFlow<Boolean> {
    val manager = context.getSystemService(ConnectivityManager::class.java)
    return callbackFlow {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                trySend(holds(capabilities))
            }

            override fun onLost(network: Network) {
                trySend(false)
            }
        }
        manager.registerDefaultNetworkCallback(callback)
        awaitClose { manager.unregisterNetworkCallback(callback) }
    }.stateIn(scope, SharingStarted.Eagerly, holds(manager.getNetworkCapabilities(manager.activeNetwork)))
}

private fun isOnline(capabilities: NetworkCapabilities?) =
    capabilities != null &&
        capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
        capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)

private fun isUnmetered(capabilities: NetworkCapabilities?) =
    capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
