package app.resona.server.net

import app.resona.server.ServerLog
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * Answers the app's "find servers on my network" broadcast (UDP, same port number as HTTP), so a
 * server is found at once instead of by trying every address. It says only the machine's name and the
 * HTTP port, which any device on the network could see anyway, and only answers private addresses.
 *
 * Not started for a server bound to this computer only: other devices couldn't connect to it.
 */
class LanDiscovery(private val host: String, private val port: Int, private val log: ServerLog) : AutoCloseable {
    @Volatile private var socket: DatagramSocket? = null

    fun start() {
        val bind = runCatching { InetAddress.getByName(host) }.getOrNull() ?: return
        if (bind.isLoopbackAddress) return
        // Listen on every address even for a specific host: broadcasts aren't sent to it.
        val s = runCatching { DatagramSocket(port) }.getOrElse {
            log.warn("network discovery is off: UDP port $port is in use")
            return
        }
        socket = s
        Thread({ serve(s) }, "resona-discovery").apply { isDaemon = true; start() }
    }

    private fun serve(s: DatagramSocket) {
        val reply = buildJsonObject {
            put("service", JsonPrimitive(SERVICE))
            put("name", JsonPrimitive(machineName()))
            put("port", JsonPrimitive(port))
        }.toString().toByteArray()
        val buf = ByteArray(256)
        while (!s.isClosed) {
            val packet = DatagramPacket(buf, buf.size)
            try {
                s.receive(packet)
                if (!isLocal(packet.address)) continue
                if (String(packet.data, 0, packet.length, Charsets.UTF_8).trim() != PROBE) continue
                s.send(DatagramPacket(reply, reply.size, packet.socketAddress))
            } catch (_: java.io.IOException) {
                if (s.isClosed) return
            }
        }
    }

    private fun isLocal(a: InetAddress) = a.isSiteLocalAddress || a.isLinkLocalAddress || a.isLoopbackAddress

    private fun machineName(): String =
        runCatching { InetAddress.getLocalHost().hostName.substringBefore('.') }.getOrNull()
            ?.takeIf { it.isNotBlank() && !it.matches(CONTAINER_ID) } ?: "Resona"

    override fun close() { socket?.close() }

    companion object {
        const val PROBE = "who is ResonaServer?"
        const val SERVICE = "resona-server"

        /** Docker's default host name says nothing to a person. */
        private val CONTAINER_ID = Regex("[0-9a-f]{12}")
    }
}
