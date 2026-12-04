package app.resona.server.routes

import app.resona.server.ServerConfig
import app.resona.server.auth.RecoveryCodes
import app.resona.server.http.parseJsonObject
import app.resona.server.http.respondJson
import app.resona.server.http.str
import app.resona.server.shared.ServerUser
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.plugins.origin
import io.ktor.server.request.receiveText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import org.mindrot.jbcrypt.BCrypt
import java.net.InetAddress
import java.util.UUID

/**
 * First run and account recovery, before anyone is signed in:
 *  - `GET /api/auth/setup` says whether the server has no accounts yet;
 *  - `POST /api/auth/setup` creates the first (admin) account, once, and signs it in. Only from
 *    this machine or the local network (a server reachable from the internet must not be claimable
 *    by a stranger), unless `RESONA_ALLOW_REMOTE_SETUP=1`;
 *  - `POST /api/auth/recover/check` and `POST /api/auth/recover` take a one-time code made on the
 *    server machine ([RecoveryCodes]): the first lists the accounts (for a forgotten username), the
 *    second sets a new password and signs in.
 */
internal class AccountSetupRoutes(private val api: ServerApi) {
    private val setupLock = Mutex()
    private val recovery = RecoveryCodes(api.config.dataDir)

    fun install(route: Route) = with(route) {
        get("/api/auth/setup") {
            call.respondJson(HttpStatusCode.OK, jsonOf("needsSetup" to api.store.users().isEmpty()))
        }

        post("/api/auth/setup") {
            val remote = call.request.origin.remoteHost
            // Behind a reverse proxy on this machine every request comes from 127.0.0.1: the client
            // the proxy saw (last X-Forwarded-For entry, X-Real-IP) must be local too.
            val forwarded = listOfNotNull(
                call.request.headers["X-Forwarded-For"]?.split(',')?.lastOrNull()?.trim()?.takeIf { it.isNotEmpty() },
                call.request.headers["X-Real-IP"]?.trim()?.takeIf { it.isNotEmpty() },
            )
            val local = (listOf(remote) + forwarded).all { isLocal(it) }
            if (!local && System.getenv("RESONA_ALLOW_REMOTE_SETUP")?.lowercase() !in setOf("1", "true", "yes")) {
                call.respondJson(HttpStatusCode.Forbidden, errorJson("For safety, the first account can only be created from the server’s own computer or local network. Open Resona there (or through an SSH tunnel), or set RESONA_ALLOW_REMOTE_SETUP=1 for one start."))
                return@post
            }
            val obj = parseJsonObject(call.receiveText())
            val username = obj?.str("username")?.trim().orEmpty()
            val password = obj?.str("password").orEmpty()
            usernameProblem(username)?.let { call.respondJson(HttpStatusCode.BadRequest, errorJson(it)); return@post }
            ServerConfig.adminPasswordProblem(password)?.let { call.respondJson(HttpStatusCode.BadRequest, errorJson("Choose another password: $it.")); return@post }
            val created = setupLock.withLock {
                if (api.store.users().isNotEmpty()) return@withLock null
                val hash = withContext(Dispatchers.Default) { BCrypt.hashpw(password, BCrypt.gensalt()) }
                val user = ServerUser(id = "user-" + UUID.randomUUID(), username = username, role = ServerUser.ROLE_ADMIN, createdAtMs = System.currentTimeMillis())
                api.store.createUser(user, hash)
                user
            } ?: run { call.respondJson(HttpStatusCode.Conflict, errorJson("This server already has an account. Sign in instead.")); return@post }
            api.activity.record("users", "Created the first admin account from $remote", created.username)
            val issued = api.sessions.create(created.id, call.request.headers[HttpHeaders.UserAgent], remote)
            call.respondJson(HttpStatusCode.Created, jsonOf("token" to issued.token, "user" to userJson(created)))
        }

        post("/api/auth/recover/check") {
            val code = parseJsonObject(call.receiveText())?.str("code").orEmpty()
            if (code.isBlank() || !recovery.check(code)) { call.respondJson(HttpStatusCode.Forbidden, errorJson(BAD_CODE)); return@post }
            val accounts = api.store.users().sortedWith(compareBy({ it.role != ServerUser.ROLE_ADMIN }, { it.username.lowercase() }))
            call.respondJson(HttpStatusCode.OK, jsonOf("accounts" to JsonArray(accounts.map { jsonOf("username" to it.username, "role" to it.role) })))
        }

        post("/api/auth/recover") {
            val obj = parseJsonObject(call.receiveText())
            val code = obj?.str("code").orEmpty()
            val username = obj?.str("username")?.trim().orEmpty()
            val password = obj?.str("password").orEmpty()
            if (code.isBlank() || !recovery.check(code)) { call.respondJson(HttpStatusCode.Forbidden, errorJson(BAD_CODE)); return@post }
            val user = api.store.userByUsername(username)
                ?: run { call.respondJson(HttpStatusCode.NotFound, errorJson("No account called “$username”")); return@post }
            val problem = if (user.role == ServerUser.ROLE_ADMIN) ServerConfig.adminPasswordProblem(password)
            else if (password.length < ServerApi.MIN_PASSWORD_LENGTH) "it is shorter than ${ServerApi.MIN_PASSWORD_LENGTH} characters" else null
            problem?.let { call.respondJson(HttpStatusCode.BadRequest, errorJson("Choose another password: $it.")); return@post }
            val hash = withContext(Dispatchers.Default) { BCrypt.hashpw(password, BCrypt.gensalt()) }
            api.store.updateUserPassword(user.id, hash)
            api.store.deleteSessionsForUser(user.id)
            recovery.consume()
            api.activity.record("auth", "Password reset with a recovery code from ${call.request.origin.remoteHost}", user.username, level = "warn")
            val issued = api.sessions.create(user.id, call.request.headers[HttpHeaders.UserAgent], call.request.origin.remoteHost)
            call.respondJson(HttpStatusCode.OK, jsonOf("token" to issued.token, "user" to userJson(user)))
        }
    }

    private fun usernameProblem(name: String): String? = when {
        name.length < 2 -> "Choose a username of at least 2 characters"
        name.length > 40 -> "Keep the username under 40 characters"
        !name.all { it.isLetterOrDigit() || it in "._-@" } -> "Use letters, numbers and . _ - @ in the username"
        else -> null
    }

    companion object {
        private const val BAD_CODE = "That code is wrong or has expired. Make a new one on the server."

        /** Loopback, private (10/8, 172.16/12, 192.168/16), link-local, CGNAT/Tailscale (100.64/10) or IPv6 ULA. */
        fun isLocal(host: String): Boolean = runCatching {
            if (host.equals("localhost", ignoreCase = true)) return true
            // Otherwise only literal addresses: never resolve a name a client sent.
            val literal = host.removePrefix("[").removeSuffix("]").substringBefore('%')
            if (!literal.matches(Regex("[0-9a-fA-F:.]+"))) return false
            val a = InetAddress.getByName(literal)
            if (a.isLoopbackAddress || a.isSiteLocalAddress || a.isLinkLocalAddress) return true
            val b = a.address
            when (b.size) {
                4 -> (b[0].toInt() and 0xff) == 100 && (b[1].toInt() and 0xc0) == 64
                16 -> (b[0].toInt() and 0xfe) == 0xfc
                else -> false
            }
        }.getOrDefault(false)
    }
}
