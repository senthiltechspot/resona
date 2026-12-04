package app.resona.server.routes

import app.resona.scanner.Scanner
import app.resona.server.ServerConfig
import app.resona.server.ServerLog
import app.resona.server.auth.RecoveryCodes
import app.resona.server.auth.SessionManager
import app.resona.server.shared.ServerUser
import app.resona.server.sqlite.ServerStore
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.mindrot.jbcrypt.BCrypt
import java.io.File
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** First-run account creation and recovery codes (no auto-generated admin password). */
class AccountSetupTest {
    private lateinit var tempDir: File
    private lateinit var dataDir: File
    private lateinit var store: ServerStore
    private val client = OkHttpClient()
    private var baseUrl = ""
    private var stopServer: (() -> Unit)? = null

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("resona-setup-test").toFile()
        dataDir = File(tempDir, "data")
        store = ServerStore(dataDir)
        val config = ServerConfig(host = "127.0.0.1", port = 0, dataDir = dataDir, scanRoots = emptyList())
        val server = embeddedServer(CIO, host = "127.0.0.1", port = 0) { }
        ServerApi(store, SessionManager(store), Scanner(), config, ServerLog("test"), server.application).routes()
        server.start(wait = false)
        baseUrl = "http://127.0.0.1:" + runBlocking { server.engine.resolvedConnectors().first().port }
        stopServer = { server.stop(100, 500) }
    }

    @After
    fun tearDown() {
        stopServer?.invoke()
        store.close()
        tempDir.deleteRecursively()
    }

    private fun call(method: String, path: String, json: String? = null, headers: Map<String, String> = emptyMap()): Pair<Int, JsonObject?> {
        val body = json?.toRequestBody("application/json".toMediaType())
        val req = Request.Builder().url(baseUrl + path).method(method, body).apply { headers.forEach { (k, v) -> header(k, v) } }.build()
        client.newCall(req).execute().use { r ->
            val text = r.body?.string().orEmpty()
            return r.code to runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull()
        }
    }

    private fun login(user: String, pw: String) = call("POST", "/api/auth/login", """{"username":"$user","password":"$pw"}""").first

    @Test
    fun `first run creates the admin once, and only from a local address`() {
        assertEquals(true, call("GET", "/api/auth/setup").second!!["needsSetup"]!!.jsonPrimitive.content.toBoolean())

        // Weak password and bad username are refused.
        assertEquals(400, call("POST", "/api/auth/setup", """{"username":"owner","password":"password"}""").first)
        assertEquals(400, call("POST", "/api/auth/setup", """{"username":"o","password":"Tr0ub4dor&3x"}""").first)

        // A public client behind a reverse proxy on this machine can't claim the server.
        val proxied = call("POST", "/api/auth/setup", """{"username":"owner","password":"Tr0ub4dor&3x"}""", mapOf("X-Forwarded-For" to "203.0.113.9"))
        assertEquals(403, proxied.first)
        assertTrue(store.users().isEmpty())

        val (code, body) = call("POST", "/api/auth/setup", """{"username":"owner","password":"Tr0ub4dor&3x"}""")
        assertEquals(201, code)
        val token = body!!["token"]!!.jsonPrimitive.content
        val me = call("GET", "/api/auth/me", headers = mapOf("Authorization" to "Bearer $token")).second!!
        assertEquals("owner", me["username"]!!.jsonPrimitive.content)
        assertEquals(ServerUser.ROLE_ADMIN, me["role"]!!.jsonPrimitive.content)

        // Never again once an account exists.
        assertEquals(409, call("POST", "/api/auth/setup", """{"username":"intruder","password":"An0ther-g00d-one"}""").first)
        assertEquals(false, call("GET", "/api/auth/setup").second!!["needsSetup"]!!.jsonPrimitive.content.toBoolean())
        assertEquals(1, store.users().size)
    }

    @Test
    fun `a recovery code lists accounts and resets a password once`() {
        store.createUser(ServerUser("u-1", "owner", ServerUser.ROLE_ADMIN, 1L), BCrypt.hashpw("old-password-1", BCrypt.gensalt()))
        store.createUser(ServerUser("u-2", "kid", ServerUser.ROLE_USER, 2L), BCrypt.hashpw("kid-password-1", BCrypt.gensalt()))
        assertEquals(200, login("owner", "old-password-1"))

        assertEquals(403, call("POST", "/api/auth/recover/check", """{"code":"AAAA-BBBB-CCCC"}""").first)

        val code = RecoveryCodes(dataDir).create()
        val accounts = call("POST", "/api/auth/recover/check", """{"code":"${code.lowercase()}"}""").second!!["accounts"]!!.jsonArray
        assertEquals(listOf("owner", "kid"), accounts.map { it.jsonObject["username"]!!.jsonPrimitive.content })

        assertEquals(400, call("POST", "/api/auth/recover", """{"code":"$code","username":"owner","password":"short"}""").first)
        val (status, body) = call("POST", "/api/auth/recover", """{"code":"$code","username":"owner","password":"N3w-and-better"}""")
        assertEquals(200, status)
        assertTrue(body!!["token"]!!.jsonPrimitive.content.isNotBlank())
        assertEquals(401, login("owner", "old-password-1"))
        assertEquals(200, login("owner", "N3w-and-better"))

        // Used up.
        assertEquals(403, call("POST", "/api/auth/recover", """{"code":"$code","username":"kid","password":"N3w-and-better"}""").first)
        assertEquals(200, login("kid", "kid-password-1"))
    }

    @Test
    fun `recovery codes expire and survive only a few wrong guesses`() {
        val codes = RecoveryCodes(dataDir)
        val code = codes.create(nowMs = 0)
        assertFalse(codes.check(code, nowMs = RecoveryCodes.LIFETIME_MS + 1))

        val fresh = codes.create()
        repeat(RecoveryCodes.MAX_TRIES) { assertFalse(codes.check("WRNG-WRNG-WRNG")) }
        assertFalse(codes.check(fresh))
    }

    @Test
    fun `only local addresses count as local`() {
        listOf("127.0.0.1", "::1", "localhost", "10.1.2.3", "192.168.1.20", "172.20.0.5", "100.101.102.103", "fd12::1", "fe80::1%en0")
            .forEach { assertTrue(AccountSetupRoutes.isLocal(it), it) }
        listOf("203.0.113.9", "8.8.8.8", "2001:db8::1", "evil.example.com", "")
            .forEach { assertFalse(AccountSetupRoutes.isLocal(it), it) }
    }
}
