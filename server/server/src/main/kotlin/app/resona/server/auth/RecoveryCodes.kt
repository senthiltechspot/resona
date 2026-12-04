package app.resona.server.auth

import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Properties

/**
 * One-time recovery codes for a forgotten username or password.
 *
 * Only someone with access to the server machine can make one: from the desktop tray ("Reset a
 * password…"), or by running `resona-server --recovery-code` there (Docker:
 * `docker exec resona /app/bin/resona-server --recovery-code`). The code is written (hashed) to
 * `<data>/recovery.properties`, which the running server reads, so it works across processes. It
 * lasts [LIFETIME_MS], survives at most [MAX_TRIES] wrong guesses, and is gone once used.
 */
class RecoveryCodes(dataDir: File) {
    private val file = File(dataDir, "recovery.properties")
    private val lock = Any()

    /** Makes a new code (replacing any earlier one) and returns it, e.g. `K7QM-4TXR-9WPD`. */
    fun create(nowMs: Long = System.currentTimeMillis()): String = synchronized(lock) {
        val random = SecureRandom()
        val code = (1..3).joinToString("-") { (1..4).map { ALPHABET[random.nextInt(ALPHABET.length)] }.joinToString("") }
        val props = Properties().apply {
            setProperty("hash", sha256(normalize(code)))
            setProperty("expiresAtMs", (nowMs + LIFETIME_MS).toString())
            setProperty("tries", "0")
        }
        file.parentFile?.mkdirs()
        file.outputStream().use { props.store(it, "Resona Server one-time recovery code (hashed)") }
        runCatching { file.setReadable(false, false); file.setReadable(true, true); file.setWritable(false, false); file.setWritable(true, true) }
        code
    }

    /** True when [code] is the current, unexpired code. A wrong guess counts towards [MAX_TRIES]. */
    fun check(code: String, nowMs: Long = System.currentTimeMillis()): Boolean = synchronized(lock) {
        val props = load() ?: return false
        val expires = props.getProperty("expiresAtMs")?.toLongOrNull() ?: 0
        val tries = props.getProperty("tries")?.toIntOrNull() ?: 0
        if (nowMs > expires || tries >= MAX_TRIES) { file.delete(); return false }
        val ok = MessageDigest.isEqual(sha256(normalize(code)).toByteArray(), props.getProperty("hash").orEmpty().toByteArray())
        if (!ok) {
            props.setProperty("tries", (tries + 1).toString())
            file.outputStream().use { props.store(it, null) }
        }
        ok
    }

    /** Uses up the code (after a successful reset). */
    fun consume() = synchronized(lock) { file.delete() }

    private fun load(): Properties? = if (!file.isFile) null else runCatching { Properties().apply { file.inputStream().use { load(it) } } }.getOrNull()

    companion object {
        const val LIFETIME_MS = 30 * 60 * 1000L
        const val MAX_TRIES = 5
        /** No 0/O, 1/I/L: easy to read out and type. */
        private const val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"

        fun normalize(code: String) = code.uppercase().filter { it.isLetterOrDigit() }

        private fun sha256(s: String): String =
            MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
