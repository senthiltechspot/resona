package app.resona.pairing

import app.resona.pairing.PairingProtocol.text
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.security.KeyPair
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** What the TV's "Sign in with your phone" screen shows. */
sealed interface HostState {
    data object Starting : HostState
    /** Ready: show [target] as a QR code. [lastError] is why the previous try failed, if one did. */
    data class Waiting(val target: PairingTarget, val lastError: String? = null) : HostState
    /** A phone connected: show [code] for the person to type on the phone. */
    data class Connected(val target: PairingTarget, val phoneName: String, val code: String) : HostState
    data class SigningIn(val phoneName: String, val account: String) : HostState
    data object SignedIn : HostState
    data class Stopped(val reason: StopReason) : HostState
}

enum class StopReason { NoNetwork, TooManyTries }

/**
 * The TV side. Listens on [bindAddress] for one phone at a time until an account signs in or the
 * screen closes. [signIn] returns null on success, otherwise the reason to show.
 */
class PairingHost(
    private val tvName: String,
    private val bindAddress: InetAddress?,
    /** The address put in the QR code (the TV's Wi-Fi / Ethernet address). */
    private val advertisedHost: String?,
    private val signIn: suspend (PairedAccount) -> String?,
    private val scope: CoroutineScope,
    private val preferredPort: Int = PairingProtocol.PREFERRED_PORT,
) : Closeable {
    private val keys: KeyPair = PairingProtocol.newKeyPair()
    private val tvKey = keys.public.encoded
    private val secret = PairingProtocol.randomToken()
    private val _state = MutableStateFlow<HostState>(HostState.Starting)
    val state: StateFlow<HostState> = _state.asStateFlow()
    private var server: ServerSocket? = null
    private var job: Job? = null
    @Volatile private var failures = 0

    /** Opens the listening socket; returns the port, or null when there is no local network. */
    fun start(): Int? {
        val host = advertisedHost ?: run { _state.value = HostState.Stopped(StopReason.NoNetwork); return null }
        val socket = listOf(preferredPort, 0).firstNotNullOfOrNull { port ->
            runCatching { ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(bindAddress, port), 1) } }.getOrNull()
        } ?: run { _state.value = HostState.Stopped(StopReason.NoNetwork); return null }
        server = socket
        val target = PairingTarget(host, socket.localPort, tvName, PairingProtocol.fingerprint(tvKey), secret)
        _state.value = HostState.Waiting(target)
        job = scope.launch(Dispatchers.IO) {
            while (isActive) {
                val client = try { socket.accept() } catch (_: SocketException) { break }
                val done = client.use { handle(it, target) }
                if (done) break
                if (failures >= MAX_FAILURES) {
                    _state.value = HostState.Stopped(StopReason.TooManyTries)
                    break
                }
            }
            runCatching { socket.close() }
        }
        return socket.localPort
    }

    /** Returns true once an account signed in. */
    private suspend fun handle(socket: Socket, target: PairingTarget): Boolean {
        var lastError: String? = null
        try {
            socket.soTimeout = CODE_TIMEOUT_MS
            val input = DataInputStream(BufferedInputStream(socket.getInputStream()))
            val output = DataOutputStream(BufferedOutputStream(socket.getOutputStream()))
            val hello = PairingProtocol.read(input)
            if (hello.text("type") != "hello") throw PairingException(PairingError.Protocol)
            val phoneKeyText = hello.text("pub") ?: throw PairingException(PairingError.Protocol)
            val phoneKey = PairingProtocol.decodeKey(phoneKeyText)
            val phoneName = hello.text("name")?.take(80)?.ifBlank { null } ?: "Phone"
            PairingProtocol.write(output, PairingProtocol.hello(PairingProtocol.encodeKey(keys.public), tvName))
            val session = PairingProtocol.session(keys, phoneKey, tvKey, phoneKey.encoded)
            _state.value = HostState.Connected(target, phoneName, session.code)

            val sealed = PairingProtocol.read(input)
            if (sealed.text("type") != "account") throw PairingException(PairingError.Protocol)
            val (proof, account) = PairingProtocol.parseAccount(
                session.open(sealed.text("nonce").orEmpty(), sealed.text("box").orEmpty()),
            )
            val proven = PairingProtocol.sameSecret(proof, session.code) || PairingProtocol.sameSecret(proof, secret)
            if (!proven) {
                failures++
                reply(output, ok = false, reason = "proof")
                throw PairingException(PairingError.WrongCode)
            }
            _state.value = HostState.SigningIn(phoneName, describe(account))
            val failure = signIn(account)
            if (failure == null) {
                // Signed in before the phone hears so: anything waiting on the phone's side sees it.
                _state.value = HostState.SignedIn
                runCatching { reply(output, ok = true) }
                return true
            }
            reply(output, ok = false, reason = "sign-in", message = failure)
            lastError = failure
        } catch (e: PairingException) {
            if (e.error == PairingError.Protocol) failures++
        } catch (_: java.io.IOException) {
            // The phone left (backed out, or the code timed out): wait for the next one.
        }
        if (_state.value !is HostState.Stopped) _state.value = HostState.Waiting(target, lastError)
        if (lastError == null) delay(RETRY_DELAY_MS)
        return false
    }

    private fun reply(output: DataOutputStream, ok: Boolean, reason: String? = null, message: String? = null) {
        PairingProtocol.write(output, buildJsonObject {
            put("type", "result")
            put("ok", ok)
            reason?.let { put("reason", it) }
            message?.let { put("message", JsonPrimitive(it.take(200))) }
        })
    }

    private fun describe(a: PairedAccount): String {
        val host = a.baseUrl.substringAfter("://", a.baseUrl).substringBefore('/')
        return listOf(a.username, host).filter { it.isNotBlank() }.joinToString(" · ")
    }

    override fun close() {
        job?.cancel()
        runCatching { server?.close() }
    }

    companion object {
        const val MAX_FAILURES = 10
        const val CODE_TIMEOUT_MS = 3 * 60_000
        const val RETRY_DELAY_MS = 1_000L
    }
}

/**
 * The phone side: [connect] reaches the TV and agrees on a key; then [send] hands over the
 * account once the TV is confirmed (QR fingerprint, or the code typed from the TV screen).
 */
class PairingClient private constructor(
    private val socket: Socket,
    private val input: DataInputStream,
    private val output: DataOutputStream,
    private val session: PairingProtocol.Session,
    private val target: PairingTarget,
    val tvName: String,
) : Closeable {
    /** True when the QR code already proved this is the TV on screen: no code to type. */
    val confirmedByQr: Boolean get() = target.fromQr

    fun codeMatches(typed: String): Boolean =
        PairingProtocol.sameSecret(PairingProtocol.normalizeCode(typed), session.code)

    /**
     * Sends [account]; returns when the TV has tried to sign in with it. [typedCode] is needed
     * unless [confirmedByQr]. Throws [PairingException].
     */
    suspend fun send(account: PairedAccount, typedCode: String? = null): Unit = withContext(Dispatchers.IO) {
        val proof = when {
            target.fromQr -> target.secret!!
            typedCode != null && codeMatches(typedCode) -> session.code
            else -> throw PairingException(PairingError.WrongCode)
        }
        try {
            socket.soTimeout = RESULT_TIMEOUT_MS
            val (nonce, box) = session.seal(PairingProtocol.accountJson(account, proof))
            PairingProtocol.write(output, buildJsonObject {
                put("type", "account"); put("nonce", nonce); put("box", box)
            })
            val result = PairingProtocol.read(input)
            if (result.text("type") != "result") throw PairingException(PairingError.Protocol)
            if ((result["ok"] as? JsonPrimitive)?.content == "true") return@withContext
            when (result.text("reason")) {
                "proof" -> throw PairingException(PairingError.WrongCode)
                "sign-in" -> throw PairingException(PairingError.SignInFailed, result.text("message"))
                else -> throw PairingException(PairingError.Protocol)
            }
        } catch (e: PairingException) {
            throw e
        } catch (_: java.io.IOException) {
            throw PairingException(PairingError.Unreachable)
        }
    }

    override fun close() { runCatching { socket.close() } }

    companion object {
        const val CONNECT_TIMEOUT_MS = 6_000
        const val RESULT_TIMEOUT_MS = 60_000

        /**
         * Connects and agrees on a key. [socketFactory] lets the app route through the Wi-Fi
         * network when mobile data is the default route. Throws [PairingException].
         */
        suspend fun connect(
            target: PairingTarget,
            phoneName: String,
            socketFactory: javax.net.SocketFactory = javax.net.SocketFactory.getDefault(),
        ): PairingClient = withContext(Dispatchers.IO) {
            val socket = socketFactory.createSocket()
            try {
                socket.connect(InetSocketAddress(target.host, target.port), CONNECT_TIMEOUT_MS)
                socket.soTimeout = CONNECT_TIMEOUT_MS * 2
                val input = DataInputStream(BufferedInputStream(socket.getInputStream()))
                val output = DataOutputStream(BufferedOutputStream(socket.getOutputStream()))
                val keys = PairingProtocol.newKeyPair()
                PairingProtocol.write(output, PairingProtocol.hello(PairingProtocol.encodeKey(keys.public), phoneName))
                val hello = PairingProtocol.read(input)
                if (hello.text("type") != "hello") throw PairingException(PairingError.Protocol)
                val tvKey = PairingProtocol.decodeKey(hello.text("pub") ?: throw PairingException(PairingError.Protocol))
                if (target.fingerprint != null &&
                    !PairingProtocol.sameSecret(PairingProtocol.fingerprint(tvKey.encoded), target.fingerprint)
                ) throw PairingException(PairingError.WrongTv)
                val session = PairingProtocol.session(keys, tvKey, tvKey.encoded, keys.public.encoded)
                val name = hello.text("name")?.take(80)?.ifBlank { null } ?: target.name ?: target.host
                // While the person reads the code off the TV.
                socket.soTimeout = PairingHost.CODE_TIMEOUT_MS
                PairingClient(socket, input, output, session, target, name)
            } catch (e: PairingException) {
                runCatching { socket.close() }; throw e
            } catch (_: java.net.SocketTimeoutException) {
                runCatching { socket.close() }; throw PairingException(PairingError.Busy)
            } catch (_: java.io.IOException) {
                runCatching { socket.close() }; throw PairingException(PairingError.Unreachable)
            }
        }
    }
}
