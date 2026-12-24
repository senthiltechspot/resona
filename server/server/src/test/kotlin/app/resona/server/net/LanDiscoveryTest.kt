package app.resona.server.net

import app.resona.server.ServerLog
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class LanDiscoveryTest {
    private fun ask(port: Int, text: String): String = DatagramSocket().use { s ->
        s.soTimeout = 700
        val bytes = text.toByteArray()
        s.send(DatagramPacket(bytes, bytes.size, InetAddress.getLoopbackAddress(), port))
        val p = DatagramPacket(ByteArray(512), 512)
        s.receive(p)
        String(p.data, 0, p.length)
    }

    private fun freePort() = ServerSocket(0).use { it.localPort }

    @Test
    fun `answers the app's probe and nothing else`() {
        val port = freePort()
        LanDiscovery("0.0.0.0", port, ServerLog("test")).use {
            it.start()
            val reply = ask(port, LanDiscovery.PROBE)
            assertTrue("\"service\":\"resona-server\"" in reply && "\"port\":$port" in reply, reply)
            assertFailsWith<SocketTimeoutException> { ask(port, "hello") }
        }
    }

    @Test
    fun `a server for this computer only stays quiet`() {
        val port = freePort()
        LanDiscovery("127.0.0.1", port, ServerLog("test")).use {
            it.start()
            assertFailsWith<java.io.IOException> { ask(port, LanDiscovery.PROBE) }
        }
    }
}
