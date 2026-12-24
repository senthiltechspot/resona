package app.resona.account

import app.resona.core.data.CredentialStore
import app.resona.server.SessionStore

/**
 * A Resona Server session, kept in the encrypted [CredentialStore] next to the account's password.
 * The entry carries the server and user it belongs to, so changing either never sends the old
 * session to the new server.
 */
class ServerSessions(private val credentials: CredentialStore, accountId: String) : SessionStore {
    private val handle = handleFor(accountId)

    override fun load(key: String): String? {
        val saved = credentials.get(handle) ?: return null
        val savedKey = saved.substringBeforeLast('\n', missingDelimiterValue = "")
        return if (savedKey == key) saved.substringAfterLast('\n').ifBlank { null } else null
    }

    override fun save(key: String, token: String) = credentials.put(handle, "$key\n$token")

    companion object {
        fun handleFor(accountId: String) = "session:$accountId"
    }
}
