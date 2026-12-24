package app.resona.server.auth

import app.resona.server.ServerConfig
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class MediaTokensTest {

    @Test
    fun `media tokens resolve to their session and expire`() {
        var clock = 1_000L
        val tokens = MediaTokens(now = { clock })
        val issued = tokens.issue("user-1", "session-hash")
        assertEquals(48, issued.token.length)
        val grant = assertNotNull(tokens.resolve(issued.token))
        assertEquals("user-1", grant.userId)
        assertEquals("session-hash", grant.sessionHash)
        assertNull(tokens.resolve("x".repeat(48)))
        clock += MediaTokens.LIFETIME_MS + 1
        assertNull(tokens.resolve(issued.token))
    }

    @Test
    fun `a restarted server still accepts the tokens players hold`() {
        val saved = HashMap<String, MediaTokens.Grant>()
        val storage = object : MediaTokens.Storage {
            override fun save(tokenHash: String, grant: MediaTokens.Grant) { saved[tokenHash] = grant }
            override fun find(tokenHash: String) = saved[tokenHash]
            override fun deleteExpired(nowMs: Long) { saved.values.removeIf { it.expiresAtMs < nowMs } }
        }
        var clock = 1_000L
        val issued = MediaTokens(storage) { clock }.issue("user-1", "session-hash")
        assertFalse(issued.token in saved.keys, "only the hash is stored")
        val restarted = MediaTokens(storage) { clock }
        assertEquals("user-1", assertNotNull(restarted.resolve(issued.token)).userId)
        clock += MediaTokens.LIFETIME_MS + 1
        assertNull(MediaTokens(storage) { clock }.resolve(issued.token))
    }

    @Test
    fun `weak admin passwords are refused and link import is off by default`() {
        for (weak in listOf("change-me", "CHANGE-ME", "password", "short", "aaaaaaaaaa", "12345678")) {
            assertNotNull(ServerConfig.adminPasswordProblem(weak), "should refuse $weak")
        }
        assertNull(ServerConfig.adminPasswordProblem("correct-horse-battery"))
        assertFalse(ServerConfig().enableLinkImport)
    }
}
