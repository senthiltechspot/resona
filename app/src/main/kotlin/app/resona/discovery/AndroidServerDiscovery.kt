package app.resona.discovery

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import app.resona.core.model.ProviderId
import app.resona.core.provider.catalog.DiscoveryHint
import app.resona.core.provider.discovery.DiscoveredServer
import app.resona.core.provider.discovery.ServerDiscovery
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * Finds music servers on the current network with mDNS (NsdManager) and the per-vendor UDP probes
 * declared on each provider descriptor (Jellyfin answers "who is JellyfinServer?" on 7359, Resona
 * Server "who is ResonaServer?" on 8169), plus a sweep of the usual ports.
 *
 * Best-effort: multicast is flaky on many Android builds, so a run that finds nothing is normal and
 * the user can always type the address by hand.
 */
class AndroidServerDiscovery(context: Context) : ServerDiscovery {
    private val appContext = context.applicationContext
    private val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
    private val nsd = appContext.getSystemService(Context.NSD_SERVICE) as? NsdManager

    /** The Wi-Fi / Ethernet network to route LAN probes through, so a Wi-Fi with no internet still
     *  reaches `192.168.x.x` even though the default route is cellular. */
    private fun lanNetwork(): android.net.Network? = cm?.let { m ->
        m.allNetworks.firstOrNull { n ->
            m.getNetworkCapabilities(n)?.let { c ->
                (c.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) ||
                    c.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET)) &&
                    !c.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR)
            } == true
        }
    }
    private val wifi = appContext.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager

    override fun discover(hints: List<DiscoveryHint>): Flow<DiscoveredServer> {
        val streams = buildList {
            hints.filterIsInstance<DiscoveryHint.Mdns>().distinct().forEach { add(mdns(it)) }
            hints.filterIsInstance<DiscoveryHint.UdpBroadcast>().forEach { add(udp(it)) }
            val sweepPorts = hints.filterIsInstance<DiscoveryHint.PortSweep>().flatMap { it.ports }.distinct()
            if (sweepPorts.isNotEmpty()) add(portSweep(sweepPorts))
        }
        return if (streams.isEmpty()) flow { } else streams.merge()
    }

    // --- mDNS ------------------------------------------------------------------------------------

    private fun mdns(hint: DiscoveryHint.Mdns): Flow<DiscoveredServer> = callbackFlow {
        val manager = nsd ?: run { close(); return@callbackFlow }
        val lock = runCatching { wifi?.createMulticastLock("resona-discovery")?.apply { setReferenceCounted(false); acquire() } }.getOrNull()

        val resolveListener = object : NsdManager.ResolveListener {
            override fun onResolveFailed(serviceInfo: NsdServiceInfo?, errorCode: Int) {}
            override fun onServiceResolved(info: NsdServiceInfo) {
                val addr = pickAddress(info) ?: return
                // Servers advertise the port they actually serve on; still emit an https variant so
                // a TLS-only reverse proxy is reachable too.
                val name = info.serviceName?.trim()?.ifBlank { addr } ?: addr
                trySend(DiscoveredServer(hint.serviceType.toProviderId(), name, addr, info.port, hint.secure))
                if (!hint.secure && (info.port == 443 || info.port == 8443)) {
                    trySend(DiscoveredServer(hint.serviceType.toProviderId(), name, addr, info.port, secure = true))
                }
            }
        }

        val discoveryListener = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(serviceType: String?, errorCode: Int) { close() }
            override fun onStopDiscoveryFailed(serviceType: String?, errorCode: Int) {}
            override fun onDiscoveryStarted(serviceType: String?) {}
            override fun onDiscoveryStopped(serviceType: String?) {}
            override fun onServiceLost(serviceInfo: NsdServiceInfo?) {}
            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                runCatching { manager.resolveService(serviceInfo, resolveListener) }
            }
        }

        runCatching { manager.discoverServices(hint.serviceType, NsdManager.PROTOCOL_DNS_SD, discoveryListener) }
            .onFailure { close(it) }

        awaitClose {
            runCatching { manager.stopServiceDiscovery(discoveryListener) }
            runCatching { lock?.release() }
        }
    }

    // --- UDP probe -------------------------------------------------------------------------------

    private fun udp(hint: DiscoveryHint.UdpBroadcast): Flow<DiscoveredServer> = flow {
        val seen = HashSet<String>()
        DatagramSocket().use { socket ->
            // Out through the Wi-Fi even when mobile data is the default route.
            runCatching { lanNetwork()?.bindSocket(socket) }
            socket.broadcast = true
            socket.soTimeout = 400
            fun ask(addr: String) = runCatching {
                socket.send(DatagramPacket(hint.probe, hint.probe.size, InetAddress.getByName(addr), hint.port))
            }
            val broadcasts = listOf("255.255.255.255") + subnetBroadcasts()
            val buf = ByteArray(4096)
            val start = System.currentTimeMillis()
            var round = 0
            while (System.currentTimeMillis() - start < 8_000 &&
                kotlinx.coroutines.currentCoroutineContext().isActive) {
                // Wi-Fi drops broadcasts easily (and some access points never pass them on), so ask
                // a few times, and once every address on the network directly.
                if (round < 4 && System.currentTimeMillis() - start >= round * 1_500L) {
                    broadcasts.forEach { ask(it) }
                    if (round == 1) localSubnetPrefixes().forEach { prefix -> (1..254).forEach { ask("$prefix.$it") } }
                    round++
                }
                val packet = DatagramPacket(buf, buf.size)
                val body = runCatching { socket.receive(packet); String(packet.data, 0, packet.length) }.getOrNull() ?: continue
                if (!body.contains(hint.replyContains)) continue
                val server = parseUdpReply(body, packet.address.hostAddress ?: continue, hint) ?: continue
                if (seen.add(server.baseUrl)) emit(server)
            }
        }
    }.flowOn(Dispatchers.IO).buffer()

    private fun parseUdpReply(body: String, from: String, hint: DiscoveryHint.UdpBroadcast): DiscoveredServer? {
        // Jellyfin/Emby reply: {"Address":"http://host:8096","Id":"...","Name":"..."}
        val json = runCatching { JSONObject(body) }.getOrNull()
        // Resona Server reply: {"service":"resona-server","name":"...","port":8169}
        if (json != null && json.optString("service") == "resona-server") {
            val port = json.optInt("port", hint.port).takeIf { it in 1..65535 } ?: hint.port
            return DiscoveredServer(ProviderId("resona_server"), json.optString("name").trim().take(80).ifBlank { from }, from, port)
        }
        if (json != null && json.has("Address")) {
            val address = json.optString("Address")
            val url = address.toHttpUrlOrNull()
            return DiscoveredServer(
                providerId = ProviderId("jellyfin"),
                name = json.optString("Name").ifBlank { url?.host ?: from },
                host = url?.host ?: from,
                port = url?.port ?: 8096,
                secure = url?.isHttps == true,
            )
        }
        return DiscoveredServer(null, from, from, hint.port, hint.secure)
    }

    private fun subnetBroadcasts(): List<String> = runCatching {
        java.net.NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.interfaceAddresses }
            .mapNotNull { it.broadcast?.hostAddress }
            .distinct()
    }.getOrDefault(emptyList())

    // --- port sweep -----------------------------------------------------------------------------


    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val sweepDispatcher = Dispatchers.IO.limitedParallelism(220)

    private fun probeClient(): OkHttpClient {
        val b = OkHttpClient.Builder()
            .connectTimeout(1200, TimeUnit.MILLISECONDS)
            .readTimeout(1500, TimeUnit.MILLISECONDS)
            .callTimeout(2500, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(false)
        lanNetwork()?.let { b.socketFactory(it.socketFactory) }
        return b.build()
    }

    /**
     * Walks every host on each local /24 and every candidate [ports], and for each open socket runs
     * a cheap HTTP probe to tell a Subsonic server from a Jellyfin one from a WebDAV share.
     *
     * Work is ordered so the port most likely to be a music server on the phone's *own* subnet is
     * tried first, and subnets are interleaved — a stray docker / hotspot interface can't starve the
     * real Wi-Fi network of scan time before the UI's timeout.
     */
    private fun portSweep(ports: List<Int>): Flow<DiscoveredServer> = channelFlow {
        val prefixes = localSubnetPrefixes()
        if (prefixes.isEmpty()) return@channelFlow
        val net = lanNetwork()
        val socketFactory = net?.socketFactory ?: javax.net.SocketFactory.getDefault()
        val http = probeClient()
        val emitted = java.util.Collections.synchronizedSet(HashSet<String>())
        // (host, port) tuples, interleaved by subnet: first the usual ports on every address, so a
        // server on .200 isn't behind 200 hosts' worth of unlikely ports.
        val (usual, others) = ports.partition { it in USUAL_PORTS }
        val work = buildList {
            for (group in listOf(usual, others)) {
                for (lastOctet in 1..254) {
                    for (prefix in prefixes) {
                        for (port in group) add("$prefix.$lastOctet" to port)
                    }
                }
            }
        }
        val gate = Semaphore(220)
        for ((host, port) in work) {
            launch(sweepDispatcher) {
                gate.withPermit {
                    if (!currentCoroutineContext().isActive) return@withPermit
                    if (!portOpen(socketFactory, host, port)) return@withPermit
                    val server = classify(http, host, port) ?: return@withPermit
                    if (emitted.add("${server.host}:${server.port}")) trySend(server)
                }
            }
        }
    }.buffer()

    private fun portOpen(factory: javax.net.SocketFactory, host: String, port: Int): Boolean = runCatching {
        factory.createSocket().use { it.connect(InetSocketAddress(host, port), CONNECT_MS); true }
    }.getOrDefault(false)

    private fun classify(http: OkHttpClient, host: String, port: Int): DiscoveredServer? {
        val secure = port == 443 || port == 8443 || port == 8920 || port == 2079
        val root = "${if (secure) "https" else "http"}://$host:$port"
        var respondedHttp = false
        fun get(path: String): String? = runCatching {
            http.newCall(Request.Builder().url("$root$path").header("User-Agent", "Resona").build())
                .execute().use { r -> respondedHttp = true; if (r.isSuccessful) r.body?.string().orEmpty() else null }
        }.getOrNull()

        // Order the guesses by which server usually owns the port, then fall through to the others.
        val subsonicFirst = port in setOf(4533, 4040, 3000, 4747, 8989)
        val checks: List<() -> DiscoveredServer?> = buildList {
            val subsonic = {
                get("/rest/ping.view?c=Resona&v=1.16.1&f=json")
                    ?.takeIf { it.contains("subsonic-response") }
                    ?.let { DiscoveredServer(ProviderId("opensubsonic"), host, host, port, secure) }
            }
            val jellyfin = {
                get("/System/Info/Public")
                    ?.takeIf { it.contains("\"Version\"") || it.contains("\"ProductName\"") || it.contains("\"Id\"") }
                    ?.let { DiscoveredServer(ProviderId("jellyfin"), host, host, port, secure) }
            }
            val resona = {
                get("/health")
                    ?.takeIf { it.contains("resona-server") }
                    ?.let { DiscoveredServer(ProviderId("resona_server"), host, host, port, secure) }
            }
            if (port == 8169) {
                add(resona)
                if (subsonicFirst) { add(subsonic); add(jellyfin) } else { add(jellyfin); add(subsonic) }
            } else {
                if (subsonicFirst) { add(subsonic); add(jellyfin) } else { add(jellyfin); add(subsonic) }
                add(resona)
            }
            add {
                runCatching {
                    http.newCall(Request.Builder().url("$root/").method("OPTIONS", null).build()).execute().use { r ->
                        respondedHttp = true
                        if (r.header("DAV") != null || r.header("Dav") != null) {
                            DiscoveredServer(ProviderId("webdav"), host, host, port, secure)
                        } else null
                    }
                }.getOrNull()
            }
        }
        checks.forEach { it()?.let { s -> return s } }
        // An open port that answered HTTP but matched nothing: still worth showing so the user can
        // pick the backend by hand (Navidrome behind a subpath, an unusual server, etc.).
        return if (respondedHttp) DiscoveredServer(null, "$host:$port", host, port, secure) else null
    }

    /**
     * The first three octets of each private IPv4 network the phone is on — Wi-Fi / Ethernet /
     * hotspot, never cellular. The phone's primary interface is listed first so its /24 is swept
     * before any docker-bridge or hotspot network.
     */
    private fun localSubnetPrefixes(): List<String> = runCatching {
        val cellular = Regex("^(rmnet|ccmni|pdp|clat|v4-rmnet|wwan)")
        val wifiFirst = compareByDescending<java.net.NetworkInterface> { it.name.orEmpty().startsWith("wlan") }
        java.net.NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && !cellular.containsMatchIn(it.name.orEmpty()) }
            .sortedWith(wifiFirst)
            .flatMap { it.interfaceAddresses }
            .mapNotNull { it.address as? java.net.Inet4Address }
            .filter { it.isSiteLocalAddress }
            .map { it.hostAddress.substringBeforeLast('.') }
            .distinct()
            .take(3)
    }.getOrDefault(emptyList())

    private companion object {
        /** Resona Server, Navidrome, Jellyfin. */
        val USUAL_PORTS = setOf(8169, 4533, 8096)

        /** A sleeping phone or Wi-Fi in power save can take a few hundred ms for the first packet. */
        const val CONNECT_MS = 450
    }

    /** Prefer a usable IPv4; fall back to a global IPv6, never a link-local one (unroutable in a URL). */
    private fun pickAddress(info: NsdServiceInfo): String? {
        val addrs = runCatching {
            if (android.os.Build.VERSION.SDK_INT >= 34) info.hostAddresses else listOfNotNull(info.host)
        }.getOrDefault(listOfNotNull(info.host))
        addrs.filterIsInstance<java.net.Inet4Address>().firstOrNull()?.hostAddress?.let { return it }
        return addrs.firstOrNull { !it.isLinkLocalAddress }?.hostAddress?.substringBefore('%')
            ?.let { if (it.contains(':')) "[$it]" else it }
    }

    private fun String.toProviderId(): ProviderId? = when {
        contains("subsonic") -> ProviderId("opensubsonic")
        contains("jellyfin") -> ProviderId("jellyfin")
        else -> null
    }
}
