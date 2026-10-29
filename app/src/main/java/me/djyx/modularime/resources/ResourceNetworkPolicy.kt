package me.djyx.modularime.resources

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import okhttp3.OkHttpClient

/** Only public pack traffic uses this policy. It cannot grant AI or input transmission consent. */
class ResourceNetworkPolicy(context: Context, private val changed: () -> Unit) {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = changed()
        override fun onLost(network: Network) = changed()
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = changed()
    }
    private var registered = false
    fun start() {
        if (registered) return
        connectivity.registerDefaultNetworkCallback(callback, Handler(Looper.getMainLooper()))
        registered = true
    }
    fun close() {
        if (registered) { connectivity.unregisterNetworkCallback(callback); registered = false }
    }
    companion object {
        fun wifiOnly(context: Context) = context.getSharedPreferences("preferences", Context.MODE_PRIVATE)
            .getBoolean("downloadWifi", true)
        private fun wifiNetwork(context: Context): Network? {
            val manager = context.getSystemService(ConnectivityManager::class.java)
            val network = manager.activeNetwork ?: return null
            val capabilities = manager.getNetworkCapabilities(network) ?: return null
            return network.takeIf { capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) }
        }
        fun allowed(context: Context) = !wifiOnly(context) || wifiNetwork(context) != null
        fun client(context: Context, base: OkHttpClient): OkHttpClient {
            if (!wifiOnly(context)) return base
            val network = wifiNetwork(context) ?: throw DownloadPaused()
            // Bind DNS and sockets to this Wi-Fi network. A lost Wi-Fi must never silently
            // fall through to the cellular default route while its callback is being delivered.
            return base.newBuilder().socketFactory(network.socketFactory)
                .dns(object : okhttp3.Dns {
                    override fun lookup(hostname: String): List<java.net.InetAddress> = network.getAllByName(hostname).toList()
                }).build()
        }
    }
}
