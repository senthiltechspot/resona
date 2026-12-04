package app.resona.pairing

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.net.Inet4Address
import java.net.InetAddress
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/** The Android side of "Sign in with your phone": networks, names, mDNS and the QR image. */
object AndroidPairing {

    /** The Wi-Fi or Ethernet network (never mobile data): an account is only sent on the LAN. */
    fun lanNetwork(context: Context): Network? {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return null
        @Suppress("DEPRECATION")
        return cm.allNetworks.firstOrNull { n ->
            cm.getNetworkCapabilities(n)?.let { c ->
                (c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) &&
                    !c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
            } == true
        }
    }

    /** This device's private IPv4 address on the local network, or null when there is none. */
    fun lanAddress(context: Context): InetAddress? {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return null
        val network = lanNetwork(context) ?: return null
        return cm.getLinkProperties(network)?.linkAddresses
            ?.map { it.address }
            ?.firstOrNull { it is Inet4Address && PairingTarget.validHost(it.hostAddress.orEmpty()) && !it.isLoopbackAddress }
    }

    /** The name people gave the device ("Living room TV"), else its model. */
    fun deviceName(context: Context): String {
        val named = runCatching {
            android.provider.Settings.Global.getString(context.contentResolver, "device_name")
        }.getOrNull()?.trim()
        if (!named.isNullOrEmpty()) return named.take(80)
        val maker = Build.MANUFACTURER.orEmpty().replaceFirstChar { it.uppercase() }
        val model = Build.MODEL.orEmpty()
        return (if (model.startsWith(maker, ignoreCase = true) || maker.isBlank()) model else "$maker $model")
            .ifBlank { "Android" }.take(80)
    }

    /** Socket factory bound to the local network, so the phone reaches the TV over Wi-Fi even when
     *  the Wi-Fi has no internet and Android prefers mobile data. */
    fun socketFactory(context: Context): javax.net.SocketFactory =
        lanNetwork(context)?.socketFactory ?: javax.net.SocketFactory.getDefault()

    /** Announces the TV on the network while its sign-in screen is open. Close to stop. */
    fun advertise(context: Context, port: Int, name: String): AutoCloseable {
        val nsd = context.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return AutoCloseable { }
        val info = NsdServiceInfo().apply {
            serviceName = name.take(60)
            serviceType = PairingProtocol.SERVICE_TYPE
            setPort(port)
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {}
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {}
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
        }
        val registered = runCatching { nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener) }.isSuccess
        return AutoCloseable { if (registered) runCatching { nsd.unregisterService(listener) } }
    }

    /**
     * TVs showing "Sign in with your phone" on this network. Best effort: multicast is unreliable
     * on some routers, so the screen also offers the QR code and typing the TV's address.
     */
    fun findTvs(context: Context): Flow<PairingTarget> = callbackFlow {
        val nsd = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
        if (nsd == null) { close(); return@callbackFlow }
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val lock = runCatching { wifi?.createMulticastLock("resona-pair")?.apply { setReferenceCounted(false); acquire() } }.getOrNull()
        // Older Android resolves one service at a time; queue them.
        val pending = ArrayDeque<NsdServiceInfo>()
        var resolving = false
        fun resolveNext() {
            if (resolving) return
            val next = pending.removeFirstOrNull() ?: return
            resolving = true
            @Suppress("DEPRECATION")
            runCatching {
                nsd.resolveService(next, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                        resolving = false; resolveNext()
                    }
                    override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                        val host = serviceInfo.host?.hostAddress
                        if (host != null && PairingTarget.validHost(host)) {
                            trySend(PairingTarget(host, serviceInfo.port, serviceInfo.serviceName))
                        }
                        resolving = false; resolveNext()
                    }
                })
            }.onFailure { resolving = false }
        }
        val discovery = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) { close() }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onServiceFound(serviceInfo: NsdServiceInfo) { pending.addLast(serviceInfo); resolveNext() }
            override fun onServiceLost(serviceInfo: NsdServiceInfo) {}
        }
        val started = runCatching { nsd.discoverServices(PairingProtocol.SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, discovery) }.isSuccess
        awaitClose {
            if (started) runCatching { nsd.stopServiceDiscovery(discovery) }
            runCatching { lock?.release() }
        }
    }

    /** A QR code as an image, black on white, one pixel per module (scale it up when drawing). */
    fun qrCode(text: String): ImageBitmap {
        val matrix = QRCodeWriter().encode(
            text, BarcodeFormat.QR_CODE, 0, 0,
            mapOf(EncodeHintType.MARGIN to 2, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M),
        )
        val w = matrix.width
        val h = matrix.height
        val pixels = IntArray(w * h) { i -> if (matrix.get(i % w, i / w)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
        return android.graphics.Bitmap.createBitmap(pixels, w, h, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
    }
}
