package io.opacly.app.data.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.map

internal enum class DeviceConnection { UNKNOWN, OFFLINE, ONLINE }

internal fun deviceConnectivity(context: Context): Flow<DeviceConnection> =
    callbackFlow<ConnectivityManager> {
        val manager = checkNotNull(context.getSystemService(ConnectivityManager::class.java))
        // A loss or capability update may refer to the previous default during a handoff.
        // Signal the collector to sample the current default outside the callback.
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { trySend(manager) }
            override fun onLost(network: Network) { trySend(manager) }
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                trySend(manager)
            }
        }
        manager.registerDefaultNetworkCallback(callback)
        trySend(manager)
        awaitClose {
            try {
                manager.unregisterNetworkCallback(callback)
            } catch (_: RuntimeException) {
                // The system service can disappear while the collector is closing.
            }
        }
    }.conflate().map { manager ->
        try {
            val caps = manager.activeNetwork?.let { manager.getNetworkCapabilities(it) }
            if (caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) &&
                !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)
            ) DeviceConnection.ONLINE else DeviceConnection.OFFLINE
        } catch (_: RuntimeException) {
            // Keep listening in case a later network change allows another successful query.
            DeviceConnection.UNKNOWN
        }
    }.catch { failure ->
        if (failure !is RuntimeException || failure is CancellationException) throw failure
        // Missing service, permission denial or callback registration failure.
        emit(DeviceConnection.UNKNOWN)
    }
