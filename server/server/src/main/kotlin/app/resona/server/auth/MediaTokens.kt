package app.resona.server.auth

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Short-lived tokens for media URLs (`?mt=`): audio/video streams, artwork and subtitles, which
 * `<audio>`, `<video>`, `<img>`, `<track>` and Media3 fetch without custom headers.
 *
 * A media token only works on media routes, expires after [LIFETIME_MS], and is tied to the
 * session that issued it, so signing out, a password reset or a revoked session ends it too.
 * The real session token never has to appear in a URL (where it could reach logs or history).
 * With a [storage] the grants (hashes only) survive a restart: players keep a media token for hours,
 * and forgetting them all on every restart stopped playback on every connected device.
 */
class MediaTokens(private val storage: Storage? = null, private val now: () -> Long = System::currentTimeMillis) {

    /** Where grants outlive the process. Only the token's SHA-256 is ever passed on. */
    interface Storage {
        fun save(tokenHash: String, grant: Grant)
        fun find(tokenHash: String): Grant?
        fun deleteExpired(nowMs: Long)
    }

    data class Grant(val userId: String, val sessionHash: String, val expiresAtMs: Long)
    data class Issued(val token: String, val expiresAtMs: Long)

    private val grants = ConcurrentHashMap<String, Grant>()
    private val random = SecureRandom()

    fun issue(userId: String, sessionHash: String): Issued {
        prune()
        val token = ByteArray(24).also(random::nextBytes).joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
        val expires = now() + LIFETIME_MS
        val key = hash(token)
        val grant = Grant(userId, sessionHash, expires)
        grants[key] = grant
        storage?.let { it.deleteExpired(now()); it.save(key, grant) }
        return Issued(token, expires)
    }

    /** The grant behind [token], or null when unknown or expired. */
    fun resolve(token: String): Grant? {
        if (token.length != 48) return null
        val key = hash(token)
        val grant = grants[key] ?: storage?.find(key)?.also { grants[key] = it } ?: return null
        if (grant.expiresAtMs < now()) { grants.remove(key); return null }
        return grant
    }

    private fun prune() {
        if (grants.size < 512) return
        val t = now()
        grants.entries.removeIf { it.value.expiresAtMs < t }
    }

    private fun hash(token: String): String =
        MessageDigest.getInstance("SHA-256").digest(token.toByteArray()).joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

    companion object {
        val LIFETIME_MS: Long = TimeUnit.HOURS.toMillis(12)
    }
}
