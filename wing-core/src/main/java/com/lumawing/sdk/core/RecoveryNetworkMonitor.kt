package com.lumawing.sdk.core

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler

/** Only active during foreground recovery. All state, including late callbacks, is handled on main. */
internal class RecoveryNetworkMonitor(
    private val app: Application,
    private val main: Handler,
    private val restored: () -> Unit,
) {
    private var observer: ConnectivityManager.NetworkCallback? = null

    fun start() {
        if (observer != null) return
        try {
            if (app.checkSelfPermission(Manifest.permission.ACCESS_NETWORK_STATE) != PackageManager.PERMISSION_GRANTED) return
            val manager = app.getSystemService(ConnectivityManager::class.java) ?: return
            // Android also reports the current network immediately on registration.
            var current = manager.activeNetwork
            var validated = current?.let { manager.getNetworkCapabilities(it) }
                ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    main.post {
                        if (observer !== this || network == current) return@post
                        current = network
                        validated = false
                        restored()
                    }
                }
                override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                    val online = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                    main.post {
                        if (observer !== this || network != current) return@post
                        if (online && !validated) restored()
                        validated = online
                    }
                }
                override fun onLost(network: Network) {
                    main.post { if (observer === this && network == current) current = null }
                }
            }
            manager.registerDefaultNetworkCallback(callback)
            observer = callback
        } catch (_: RuntimeException) {
            // A missing network-state permission or callback quota must not disable timed retries.
        }
    }

    fun stop() {
        val callback = observer ?: return
        observer = null
        runCatching { app.getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(callback) }
    }
}
