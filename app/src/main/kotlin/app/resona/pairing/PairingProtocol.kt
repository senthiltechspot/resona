package app.resona.pairing

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString

/**
 * "Sign in with your phone": a phone that is already signed in hands its account to a TV on the
 * same network, so nobody has to type a server address and password with a remote.
 *
 * The TV listens on the local network ([PairingHost]) and shows a QR code and, once a phone
 * connects, a 6-digit code. The exchange:
 *
 *  1. phone → TV `hello` with a fresh P-256 public key; TV → phone `hello` with its own key (made
 *     when the sign-in screen opened; the QR code carries a fingerprint of it).
 *  2. Both sides derive, from the ECDH secret and both keys, an AES-256-GCM key and a 6-digit code.
 *     The TV shows the code. The phone either checks the TV's key against the QR fingerprint, or
 *     asks the person to type the code from the TV screen; a device in the middle would produce a
 *     different code, so either way the phone knows it reached the TV on the screen.
 *  3. phone → TV `account`: the account, encrypted, with a proof that the phone saw the TV screen
 *     (the code, or the one-time secret from the QR). The TV refuses anything without it, so a
 *     device on the network can't push an account onto the TV either.
 *  4. TV → phone `result`: whether signing in with that account worked.
 *
 * Nothing here is logged, and the password only ever travels encrypted.
 */
object PairingProtocol {
    const val VERSION = 1
    const val SERVICE_TYPE = "_resona-pair._tcp."
    /** Tried first so a TV address alone is enough to connect; any free port otherwise. */
    const val PREFERRED_PORT = 47815
    const val URI_SCHEME = "resona"
    const val URI_HOST = "pair"
    const val CODE_LENGTH = 6

    private const val MAX_FRAME = 64 * 1024
    private val AAD = "resona-pair-v1".toByteArray()
    private val random = SecureRandom()
    private val json = Json { ignoreUnknownKeys = true }

    fun newKeyPair(): KeyPair = KeyPairGenerator.getInstance("EC").apply {
        initialize(ECGenParameterSpec("secp256r1"), random)
    }.generateKeyPair()

    fun randomToken(bytes: Int = 16): String = ByteArray(bytes).also(random::nextBytes).toByteString().base64Url().trimEnd('=')

    /** Short, URL-safe fingerprint of a public key, carried in the QR code. */
    fun fingerprint(publicKey: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(publicKey).copyOf(16).toByteString().base64Url().trimEnd('=')

    fun encodeKey(key: PublicKey): String = key.encoded.toByteString().base64()

    fun decodeKey(text: String): PublicKey {
        val bytes = text.decodeBase64()?.toByteArray() ?: throw PairingException(PairingError.Protocol)
        return runCatching { KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(bytes)) }
            .getOrElse { throw PairingException(PairingError.Protocol) }
    }

    /** What both sides derive once they hold each other's public keys. */
    class Session internal constructor(private val key: ByteArray, val code: String) {
        fun seal(plain: ByteArray): Pair<String, String> {
            val nonce = ByteArray(12).also(random::nextBytes)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
            cipher.updateAAD(AAD)
            return nonce.toByteString().base64() to cipher.doFinal(plain).toByteString().base64()
        }

        fun open(nonce: String, box: String): ByteArray {
            val n = nonce.decodeBase64()?.toByteArray() ?: throw PairingException(PairingError.Protocol)
            val b = box.decodeBase64()?.toByteArray() ?: throw PairingException(PairingError.Protocol)
            return runCatching {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, n))
                cipher.updateAAD(AAD)
                cipher.doFinal(b)
            }.getOrElse { throw PairingException(PairingError.Protocol) }
        }
    }

    /** [tvKey] and [phoneKey] are the encoded public keys, so both sides hash the same bytes. */
    fun session(own: KeyPair, peer: PublicKey, tvKey: ByteArray, phoneKey: ByteArray): Session {
        val shared = KeyAgreement.getInstance("ECDH").run {
            init(own.private)
            doPhase(peer, true)
            generateSecret()
        }
        val salt = MessageDigest.getInstance("SHA-256").digest(tvKey + phoneKey)
        val prk = hmac(salt, shared)
        val key = hmac(prk, "resona-pair-v1 key".toByteArray() + 1.toByte()).copyOf(32)
        val codeBytes = hmac(prk, "resona-pair-v1 code".toByteArray() + 1.toByte())
        val number = ((codeBytes[0].toLong() and 0xff) shl 24) or ((codeBytes[1].toLong() and 0xff) shl 16) or
            ((codeBytes[2].toLong() and 0xff) shl 8) or (codeBytes[3].toLong() and 0xff)
        val code = (number % 1_000_000).toString().padStart(CODE_LENGTH, '0')
        return Session(key, code)
    }

    private fun hmac(key: ByteArray, data: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, "HmacSHA256")); doFinal(data) }

    fun sameSecret(a: String, b: String): Boolean = MessageDigest.isEqual(a.toByteArray(), b.toByteArray())

    /** Digits only, so "482 913" and "482913" both match. */
    fun normalizeCode(input: String): String = input.filter(Char::isDigit)

    // --- framing ---------------------------------------------------------------------------------

    fun write(out: DataOutputStream, message: JsonObject) {
        val bytes = message.toString().toByteArray(Charsets.UTF_8)
        out.writeInt(bytes.size)
        out.write(bytes)
        out.flush()
    }

    fun read(input: DataInputStream): JsonObject {
        val size = input.readInt()
        if (size <= 0 || size > MAX_FRAME) throw PairingException(PairingError.Protocol)
        val bytes = ByteArray(size)
        input.readFully(bytes)
        return runCatching { json.parseToJsonElement(bytes.toString(Charsets.UTF_8)).jsonObject }
            .getOrElse { throw PairingException(PairingError.Protocol) }
    }

    fun JsonObject.text(key: String): String? = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content

    fun hello(publicKey: String, name: String) = buildJsonObject {
        put("type", "hello"); put("v", VERSION); put("pub", publicKey); put("name", name.take(80))
    }

    // --- the account -----------------------------------------------------------------------------

    fun accountJson(account: PairedAccount, proof: String): ByteArray = buildJsonObject {
        put("proof", proof)
        put("account", buildJsonObject {
            put("provider", account.providerId)
            put("url", account.baseUrl)
            put("user", account.username)
            put("secret", account.secret)
            put("cleartext", account.allowCleartext)
            put("extras", JsonObject(account.extras.mapValues { JsonPrimitive(it.value) }))
        })
    }.toString().toByteArray(Charsets.UTF_8)

    /** Returns the proof and the account; throws on anything malformed. */
    fun parseAccount(bytes: ByteArray): Pair<String, PairedAccount> {
        val obj = runCatching { json.parseToJsonElement(bytes.toString(Charsets.UTF_8)).jsonObject }
            .getOrElse { throw PairingException(PairingError.Protocol) }
        val a = obj["account"] as? JsonObject ?: throw PairingException(PairingError.Protocol)
        val account = PairedAccount(
            providerId = a.text("provider") ?: throw PairingException(PairingError.Protocol),
            baseUrl = a.text("url").orEmpty(),
            username = a.text("user").orEmpty(),
            secret = a.text("secret").orEmpty(),
            allowCleartext = (a["cleartext"] as? JsonPrimitive)?.booleanOrNull ?: false,
            extras = (a["extras"] as? JsonObject)?.mapNotNull { (k, v) ->
                (v as? JsonPrimitive)?.takeIf { it.isString }?.let { k to it.content }
            }?.toMap().orEmpty(),
        )
        return (obj.text("proof") ?: "") to account
    }
}

/** An account as it travels from phone to TV. [secret] is the password; never log this. */
data class PairedAccount(
    val providerId: String,
    val baseUrl: String,
    val username: String,
    val secret: String,
    val allowCleartext: Boolean,
    val extras: Map<String, String>,
) {
    override fun toString(): String = "PairedAccount($providerId, $baseUrl, $username)"
}

/** Where to reach a TV, from its QR code, a network search or a typed address. */
data class PairingTarget(
    val host: String,
    val port: Int = PairingProtocol.PREFERRED_PORT,
    val name: String? = null,
    /** From the QR code: the TV's key fingerprint and one-time secret. */
    val fingerprint: String? = null,
    val secret: String? = null,
) {
    val fromQr: Boolean get() = fingerprint != null && secret != null

    fun toUri(): String = buildString {
        append(PairingProtocol.URI_SCHEME).append("://").append(PairingProtocol.URI_HOST)
        append("?h=").append(enc(host)).append("&p=").append(port)
        fingerprint?.let { append("&f=").append(enc(it)) }
        secret?.let { append("&s=").append(enc(it)) }
        name?.let { append("&n=").append(enc(it)) }
    }

    companion object {
        /** Parses a `resona://pair?…` link from a QR code; null for anything else. */
        fun parse(uri: String): PairingTarget? {
            val trimmed = uri.trim()
            val prefix = "${PairingProtocol.URI_SCHEME}://${PairingProtocol.URI_HOST}"
            if (!trimmed.startsWith(prefix, ignoreCase = true)) return null
            val query = trimmed.substringAfter('?', "").split('&').mapNotNull {
                val k = it.substringBefore('=', "")
                if (k.isEmpty()) null else k to dec(it.substringAfter('=', ""))
            }.toMap()
            val host = query["h"]?.takeIf { validHost(it) } ?: return null
            val port = query["p"]?.toIntOrNull()?.takeIf { it in 1..65535 } ?: PairingProtocol.PREFERRED_PORT
            return PairingTarget(host, port, query["n"]?.take(80), query["f"], query["s"])
        }

        /**
         * A typed TV address: "192.168.1.20" or "192.168.1.20:47815". Only private-network
         * addresses: an account is never sent across the internet.
         */
        fun fromTyped(input: String): PairingTarget? {
            val t = input.trim()
            val host = t.substringBefore(':')
            val port = t.substringAfter(':', "").toIntOrNull()?.takeIf { it in 1..65535 } ?: PairingProtocol.PREFERRED_PORT
            return if (validHost(host)) PairingTarget(host, port) else null
        }

        /** IPv4 in a private, link-local or loopback range. */
        fun validHost(host: String): Boolean {
            val parts = host.split('.')
            if (parts.size != 4) return false
            val n = parts.map { p -> p.toIntOrNull()?.takeIf { it in 0..255 && p.length in 1..3 } ?: return false }
            return n[0] == 10 || (n[0] == 172 && n[1] in 16..31) || (n[0] == 192 && n[1] == 168) ||
                (n[0] == 169 && n[1] == 254) || n[0] == 127
        }

        private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")
        private fun dec(s: String) = runCatching { java.net.URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)
    }
}

enum class PairingError {
    /** Couldn't reach the TV, or the connection dropped. */
    Unreachable,
    /** The typed code didn't match the TV's. */
    WrongCode,
    /** The TV's key didn't match the QR code: not the TV on screen. */
    WrongTv,
    /** The TV is busy with another phone, or closed its sign-in screen. */
    Busy,
    /** The TV couldn't sign in with the account (its reason is shown). */
    SignInFailed,
    /** Malformed or unexpected data. */
    Protocol,
}

class PairingException(val error: PairingError, val detail: String? = null) : IOException(error.name)
