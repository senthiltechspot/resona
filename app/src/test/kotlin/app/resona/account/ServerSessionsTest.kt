package app.resona.account

import app.resona.core.data.CredentialStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ServerSessionsTest {
    private val store = object : CredentialStore {
        val map = HashMap<String, String>()
        override fun put(handle: String, secret: String) { map[handle] = secret }
        override fun get(handle: String) = map[handle]
        override fun remove(handle: String) { map.remove(handle) }
    }

    @Test fun `a session is only given back to the server and user it was made for`() {
        val sessions = ServerSessions(store, "acct")
        sessions.save("https://a.example|me", "tok")
        assertEquals("tok", sessions.load("https://a.example|me"))
        assertNull(sessions.load("https://b.example|me"))
        assertNull(sessions.load("https://a.example|other"))
        assertNull(ServerSessions(store, "other").load("https://a.example|me"))
    }
}
