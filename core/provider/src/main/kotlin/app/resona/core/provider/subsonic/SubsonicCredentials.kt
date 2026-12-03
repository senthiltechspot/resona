package app.resona.core.provider.subsonic

import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Connection parameters for one Navidrome / OpenSubsonic server account.
 *
 * The password is held only long enough to derive per-request auth tokens and is never persisted by
 * this module; persistence uses an opaque credential handle stored elsewhere.
 */
data class SubsonicCredentials(
    val baseUrl: String,
    val username: String,
    val password: String,
    val clientName: String = "Resona",
    val apiVersion: String = "1.16.1",
    /** When true, send legacy hex-encoded password (`p=enc:...`) instead of salted token auth. */
    val legacyAuth: Boolean = false,
    /**
     * SEC-2: cleartext HTTP is refused unless the user opted in for *this* server. This flag is
     * per-account, never global.
     */
    val allowCleartext: Boolean = false,
    /**
     * Accept self-signed / invalid TLS certificates for [host] only. A real downgrade — set only
     * from an explicit, warned opt-in on the connect screen, per-account, never global.
     */
    val allowInsecureTls: Boolean = false,
    /** Extra request headers to send to [host] (reverse-proxy auth). Never logged. */
    val extraHeaders: Map<String, String> = emptyMap(),
) {
    init {
        require(baseUrl.isNotBlank()) { "baseUrl is required" }
        require(username.isNotBlank()) { "username is required" }
        require(password.isNotEmpty()) { "password is required" }
    }

    val normalizedBaseUrl: String = baseUrl.trim().trimEnd('/')

    /** Host the credentials belong to; auth is never sent anywhere else (SEC-5). */
    internal val host: String =
        normalizedBaseUrl.substringAfter("://", normalizedBaseUrl).substringBefore('/').substringBefore(':')

    internal val isCleartext: Boolean = normalizedBaseUrl.startsWith("http://", ignoreCase = true)

    internal fun authParams(random: SecureRandom = SecureRandom()): List<Pair<String, String>> {
        val common = listOf(
            "u" to username,
            "v" to apiVersion,
            "c" to clientName,
            "f" to "json",
        )
        if (legacyAuth) {
            val hex = password.toByteArray(Charsets.UTF_8).joinToString("") { "%02x".format(it) }
            return common + ("p" to "enc:$hex")
        }
        val salt = ByteArray(12).also(random::nextBytes).joinToString("") { "%02x".format(it) }
        val token = md5(password + salt)
        return common + listOf("t" to token, "s" to salt)
    }

    private fun md5(value: String): String =
        MessageDigest.getInstance("MD5").digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
