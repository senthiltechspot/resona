package app.resona.server.auth

import app.resona.server.shared.IssuedToken
import app.resona.server.shared.ServerSession
import app.resona.server.sqlite.ServerStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

/**
 * Issues bearer tokens for users. Only SHA-256 hashes of the tokens are stored; the raw token is
 * returned once at login ([IssuedToken.token]).
 */
class SessionManager(private val store: ServerStore) {

    fun create(userId: String, userAgent: String? = null, ip: String? = null): IssuedToken {
        store.deleteExpiredSessions()
        val token = ByteArray(32).also { SecureRandom().nextBytes(it) }.toHex()
        val hash = sha256Hex(token)
        val now = System.currentTimeMillis()
        val expiresAt = now + IDLE_MS
        val session = ServerSession(tokenHash = hash, userId = userId, expiresEpochMs = expiresAt)
        store.insertSession(session, userAgent, ip, now)
        return IssuedToken(token, session)
    }

    fun findByToken(token: String): ServerSession? {
        val session = store.session(sha256Hex(token)) ?: return null
        if (session.expiresEpochMs < System.currentTimeMillis()) {
            store.deleteSession(session.tokenHash)
            return null
        }
        return session
    }

    fun sha256Hex(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)).toHex()

    companion object {
        /** A device that connects at least this often stays signed in. */
        val IDLE_MS: Long = TimeUnit.DAYS.toMillis(180)
        /** However active, a session ends this long after sign-in. */
        val MAX_AGE_MS: Long = TimeUnit.DAYS.toMillis(365)
    }

    private fun ByteArray.toHex(): String = joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
}
