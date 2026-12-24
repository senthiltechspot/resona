package app.resona.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient

/**
 * When the phone's Wi-Fi has no internet, Android routes app traffic over cellular by default — so a
 * request to a `192.168.x.x` server fails with "no route" even though the server is right there.
 *
 * [forHost] returns an OkHttpClient whose sockets are pinned to the Wi-Fi / Ethernet network for
 * private-range hosts, so a LAN music server connects regardless of the default route. For public
 * hosts it returns null and the caller uses its normal client.
 */
class LanHttp(context: Context) {
    private val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    /**
     * Picks the Wi-Fi / Ethernet network for each new connection, not once: a client made at home
     * keeps working after the phone left and came back (a [Network] is dead once it disconnects).
     */
    private val sockets = object : javax.net.SocketFactory() {
        private fun current(): javax.net.SocketFactory = localNetwork()?.socketFactory ?: getDefault()
        override fun createSocket(): java.net.Socket = current().createSocket()
        override fun createSocket(host: String, port: Int): java.net.Socket = current().createSocket(host, port)
        override fun createSocket(host: String, port: Int, local: java.net.InetAddress, localPort: Int): java.net.Socket =
            current().createSocket(host, port, local, localPort)
        override fun createSocket(host: java.net.InetAddress, port: Int): java.net.Socket = current().createSocket(host, port)
        override fun createSocket(host: java.net.InetAddress, port: Int, local: java.net.InetAddress, localPort: Int): java.net.Socket =
            current().createSocket(host, port, local, localPort)
    }

    private val client by lazy {
        OkHttpClient.Builder()
            .socketFactory(sockets)
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    fun forHost(rawHost: String): OkHttpClient? {
        val host = rawHost.trim().substringAfter("://").substringBefore('/')
            .substringBeforeLast(':').removeSurrounding("[", "]")
        if (host.isEmpty() || !isPrivate(host)) return null
        return client
    }

    private fun localNetwork(): Network? {
        val m = cm ?: return null
        val nets = m.allNetworks
        // An explicit Wi-Fi / Ethernet network first.
        nets.firstOrNull { n ->
            m.getNetworkCapabilities(n)?.let { c ->
                (c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) &&
                    !c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
            } == true
        }?.let { return it }
        // Otherwise any non-cellular, non-VPN network that actually has a private-range address.
        return nets.firstOrNull { n ->
            val c = m.getNetworkCapabilities(n) ?: return@firstOrNull false
            if (c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            ) {
                return@firstOrNull false
            }
            m.getLinkProperties(n)?.linkAddresses?.any { it.address.isSiteLocalAddress } == true
        }
    }

    private fun isPrivate(host: String): Boolean = runCatching {
        val addr = java.net.InetAddress.getByName(host)
        addr.isSiteLocalAddress || addr.isLinkLocalAddress || addr.isLoopbackAddress ||
            host.endsWith(".local", ignoreCase = true)
    }.getOrDefault(host.endsWith(".local", ignoreCase = true))
}
