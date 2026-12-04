package app.resona.pairing

import java.net.InetAddress
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

class PairingTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val hosts = mutableListOf<PairingHost>()
    private val account = PairedAccount(
        providerId = "resona_server",
        baseUrl = "https://music.example.com",
        username = "sam",
        secret = "correct horse battery staple",
        allowCleartext = false,
        extras = mapOf("headers" to "X-Test: 1", "label" to "Home"),
    )

    @AfterTest fun tearDown() { hosts.forEach { it.close() }; scope.cancel() }

    private fun host(signIn: suspend (PairedAccount) -> String? = { null }): Pair<PairingHost, PairingTarget> {
        val h = PairingHost("Living room TV", InetAddress.getLoopbackAddress(), "127.0.0.1", signIn, scope, preferredPort = 0)
        hosts += h
        assertNotNull(h.start())
        val waiting = h.state.value
        assertIs<HostState.Waiting>(waiting)
        return h to waiting.target
    }

    @Test fun `qr link round-trips`() {
        val t = PairingTarget("192.168.1.20", 47815, "Living room TV", "abc_-", "s3cr+t")
        assertEquals(t, PairingTarget.parse(t.toUri()))
        assertNull(PairingTarget.parse("https://example.com/pair?h=192.168.1.20"))
    }

    @Test fun `only private network addresses are accepted`() {
        assertNotNull(PairingTarget.fromTyped("192.168.1.20"))
        assertEquals(1234, PairingTarget.fromTyped("10.0.0.5:1234")?.port)
        assertNull(PairingTarget.fromTyped("8.8.8.8"))
        assertNull(PairingTarget.fromTyped("music.example.com"))
        assertNull(PairingTarget.parse("resona://pair?h=1.2.3.4&p=1"))
    }

    @Test fun `account arrives intact with the typed code`() = runBlocking<Unit> {
        var received: PairedAccount? = null
        val (h, target) = host { received = it; null }
        // A typed address has no fingerprint or secret: the code is the only proof.
        val client = PairingClient.connect(PairingTarget(target.host, target.port), "Pixel")
        val connected = withTimeout(5_000) { h.state.first { it is HostState.Connected } } as HostState.Connected
        assertEquals("Pixel", connected.phoneName)
        assertEquals("Living room TV", client.tvName)
        assertFalse(client.confirmedByQr)
        assertFalse(client.codeMatches("000000".takeIf { it != connected.code } ?: "111111"))
        assertTrue(client.codeMatches(connected.code.chunked(3).joinToString(" ")))
        client.send(account, connected.code)
        client.close()
        assertEquals(account, received)
        assertEquals(account.secret, received?.secret)
        assertIs<HostState.SignedIn>(h.state.value)
    }

    @Test fun `qr link needs no code`() = runBlocking<Unit> {
        var received: PairedAccount? = null
        val (h, target) = host { received = it; null }
        val client = PairingClient.connect(PairingTarget.parse(target.toUri())!!, "Pixel")
        assertTrue(client.confirmedByQr)
        client.send(account)
        client.close()
        assertEquals(account, received)
        assertIs<HostState.SignedIn>(h.state.value)
    }

    @Test fun `a different tv than the qr code is refused`() = runBlocking<Unit> {
        val (_, target) = host()
        val forged = target.copy(fingerprint = PairingProtocol.fingerprint(PairingProtocol.newKeyPair().public.encoded))
        val e = assertFailsWith<PairingException> { PairingClient.connect(forged, "Pixel") }
        assertEquals(PairingError.WrongTv, e.error)
    }

    @Test fun `a wrong code is never sent`() = runBlocking<Unit> {
        var received: PairedAccount? = null
        val (h, target) = host { received = it; null }
        val client = PairingClient.connect(PairingTarget(target.host, target.port), "Pixel")
        val connected = withTimeout(5_000) { h.state.first { it is HostState.Connected } } as HostState.Connected
        val wrong = if (connected.code == "123456") "654321" else "123456"
        val e = assertFailsWith<PairingException> { client.send(account, wrong) }
        assertEquals(PairingError.WrongCode, e.error)
        client.close()
        assertNull(received)
    }

    @Test fun `tv refuses an account without proof, then accepts the next phone`() = runBlocking<Unit> {
        var received: PairedAccount? = null
        val (h, target) = host { received = it; null }
        // A device that skips the code: it can't know it, so it sends a guess.
        val attacker = PairingClient.connect(target.copy(secret = "guess"), "Intruder")
        val e = assertFailsWith<PairingException> { attacker.send(account.copy(username = "intruder")) }
        assertEquals(PairingError.WrongCode, e.error)
        attacker.close()
        assertNull(received)
        withTimeout(5_000) { h.state.first { it is HostState.Waiting } }

        val phone = PairingClient.connect(target, "Pixel")
        phone.send(account)
        phone.close()
        assertEquals("sam", received?.username)
    }

    @Test fun `a failed sign-in reaches the phone and the tv keeps waiting`() = runBlocking<Unit> {
        val (h, target) = host { "Wrong username or password" }
        val client = PairingClient.connect(target, "Pixel")
        val e = assertFailsWith<PairingException> { client.send(account) }
        client.close()
        assertEquals(PairingError.SignInFailed, e.error)
        assertEquals("Wrong username or password", e.detail)
        val waiting = withTimeout(5_000) { h.state.first { it is HostState.Waiting } } as HostState.Waiting
        assertEquals("Wrong username or password", waiting.lastError)
    }

    @Test fun `password never appears in toString`() {
        assertFalse(account.toString().contains(account.secret))
    }
}
