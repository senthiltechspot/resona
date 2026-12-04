package app.resona.server.routes

import app.resona.scanner.Scanner
import app.resona.server.ServerConfig
import app.resona.server.ServerLog
import app.resona.server.auth.SessionManager
import app.resona.server.shared.ScanRoot
import app.resona.server.shared.ServerUser
import app.resona.server.sqlite.ServerStore
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Call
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
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The live playback stream (`/api/playback/events`): per-user isolation, commands, reconnects. */
class PlaybackPushTest {

    private lateinit var tempDir: File
    private lateinit var store: ServerStore
    private lateinit var api: ServerApi
    private val client = OkHttpClient.Builder().readTimeout(10, TimeUnit.SECONDS).build()
    private var baseUrl = ""
    private var stopServer: (() -> Unit)? = null
    private val streams = mutableListOf<Stream>()

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("resona-push").toFile()
        val mediaDir = File(tempDir, "media").apply { mkdirs() }
        // A file the scanner accepts as a track (tags aren't needed here).
        File(mediaDir, "Song.mp3").writeBytes(ByteArray(2048) { 0xFF.toByte() })
        val dataDir = File(tempDir, "data")
        store = ServerStore(dataDir)
        val scanner = Scanner()
        store.createUser(ServerUser("u-1", "listener", ServerUser.ROLE_USER, 1L), BCrypt.hashpw("listenpass", BCrypt.gensalt()))
        store.createUser(ServerUser("u-2", "other", ServerUser.ROLE_USER, 2L), BCrypt.hashpw("otherpass", BCrypt.gensalt()))
        val config = ServerConfig(host = "127.0.0.1", port = 0, dataDir = dataDir, scanRoots = listOf(ScanRoot.Local(mediaDir)))
        val server = embeddedServer(CIO, host = "127.0.0.1", port = 0) { }
        api = ServerApi(store, SessionManager(store), scanner, config, ServerLog("test"), server.application)
        api.playbackHub.heartbeatMs = 300
        api.routes()
        store.replaceAll(scanner.scanRoots(api.allScanRoots))
        server.start(wait = false)
        baseUrl = "http://127.0.0.1:" + runBlocking { server.engine.resolvedConnectors().first().port }
        stopServer = { server.stop(100, 500) }
    }

    @After
    fun tearDown() {
        streams.forEach { it.close() }
        stopServer?.invoke()
        store.close()
        tempDir.deleteRecursively()
    }

    private fun login(username: String, password: String): String {
        val body = """{"username":"$username","password":"$password"}""".toRequestBody("application/json".toMediaType())
        client.newCall(Request.Builder().url("$baseUrl/api/auth/login").post(body).build()).execute().use { r ->
            return Json.parseToJsonElement(r.body!!.string()).jsonObject["token"]!!.jsonPrimitive.content
        }
    }

    private fun call(method: String, path: String, token: String?, json: String? = null): Pair<Int, String> {
        val b = Request.Builder().url("$baseUrl$path")
        if (token != null) b.header("Authorization", "Bearer $token")
        b.method(method, json?.toRequestBody("application/json".toMediaType()))
        client.newCall(b.build()).execute().use { r -> return r.code to r.body!!.string() }
    }

    /** An open event stream, read on a background thread into [events] (`"end"` when it closes). */
    private inner class Stream(val call: Call) {
        val events = LinkedBlockingQueue<Pair<String, JsonObject?>>()
        var code = 0

        fun start(): Stream {
            val response = call.execute()
            code = response.code
            if (!response.isSuccessful) { response.close(); return this }
            Thread {
                runCatching {
                    response.body!!.source().use { src ->
                        var event = "message"
                        while (true) {
                            val line = src.readUtf8Line() ?: break
                            when {
                                line.startsWith("event: ") -> event = line.removePrefix("event: ")
                                line.startsWith("data: ") -> events += event to Json.parseToJsonElement(line.removePrefix("data: ")).jsonObject
                                line.isEmpty() -> event = "message"
                            }
                        }
                    }
                }
                events += "end" to null
            }.apply { isDaemon = true }.start()
            return this
        }

        /** The next event named [name], skipping pings and device lists unless asked for. */
        fun next(name: String, timeoutMs: Long = 5_000): JsonObject? {
            val deadline = System.currentTimeMillis() + timeoutMs
            while (true) {
                val left = deadline - System.currentTimeMillis()
                if (left <= 0) return null
                val (event, data) = events.poll(left, TimeUnit.MILLISECONDS) ?: return null
                if (event == name) return data ?: JsonObject(emptyMap())
                if (event == "end") return null
            }
        }

        /** Whether an event named [name] arrives within [ms] (pings and device lists don't count). */
        fun receives(name: String, ms: Long): Boolean = next(name, ms) != null

        fun close() = call.cancel()
    }

    private fun open(token: String?, deviceId: String, deviceName: String = deviceId, query: String = ""): Stream {
        val b = Request.Builder().url("$baseUrl/api/playback/events?deviceId=$deviceId&deviceName=$deviceName$query")
        if (token != null) b.header("Authorization", "Bearer $token")
        return Stream(client.newCall(b.build())).start().also { streams += it }
    }

    private fun trackId(): String = store.tracks().first().id
    private fun save(token: String, deviceId: String, playing: Boolean, positionMs: Long, takeover: Boolean = true) =
        call("PUT", "/api/playback", token, """{"deviceId":"$deviceId","deviceName":"$deviceId","trackId":"${trackId()}","positionMs":$positionMs,"playing":$playing,"takeover":$takeover}""")

    @Test
    fun `the stream needs the session in the Authorization header`() {
        val token = login("listener", "listenpass")
        assertEquals(401, open(null, "web-aaaaaaaa").code)
        // A token in the URL is never accepted.
        assertEquals(401, open(null, "web-aaaaaaaa", query = "&token=$token").code)
        assertEquals(400, open(token, "bad id!").code)
        val ok = open(token, "web-aaaaaaaa")
        assertEquals(200, ok.code)
        assertEquals("web-aaaaaaaa", ok.next("hello")!!["deviceId"]!!.jsonPrimitive.content)
        assertEquals(JsonNull, ok.next("state")!!["state"])
    }

    @Test
    fun `saves, device lists and commands reach only the same user's devices`() {
        val listener = login("listener", "listenpass")
        val listenerPhone = login("listener", "listenpass")
        val other = login("other", "otherpass")
        val web = open(listener, "web-aaaaaaaa", "Chrome")
        val phone = open(listenerPhone, "phone-bbbbbbbb", "Pixel")
        val stranger = open(other, "web-cccccccc", "Firefox")
        listOf(web, phone, stranger).forEach { assertNotNull(it.next("state")) }

        // The web stream sees the phone come online; the other user's list holds only their own device.
        var devices: List<String>
        do {
            devices = web.next("devices")!!["devices"]!!.jsonArray.map { it.jsonObject["deviceId"]!!.jsonPrimitive.content }
        } while (devices.size < 2)
        assertEquals(setOf("web-aaaaaaaa", "phone-bbbbbbbb"), devices.toSet())
        val strangerDevices = stranger.next("devices")!!["devices"]!!.jsonArray.map { it.jsonObject["deviceId"]!!.jsonPrimitive.content }
        assertEquals(listOf("web-cccccccc"), strangerDevices)

        // The phone starts playing: both of the listener's streams get it at once, the other user's doesn't.
        assertEquals(200, save(listenerPhone, "phone-bbbbbbbb", playing = true, positionMs = 12_000).first)
        val pushed = web.next("state")!!["state"]!!.jsonObject
        assertEquals("phone-bbbbbbbb", pushed["deviceId"]!!.jsonPrimitive.content)
        assertEquals("true", pushed["playing"]!!.jsonPrimitive.content)
        assertEquals("12000", pushed["positionMs"]!!.jsonPrimitive.content)
        assertNotNull(pushed["track"]!!.jsonObject["title"])
        assertNotNull(phone.next("state"))
        assertTrue(!stranger.receives("state", 800), "another user's save must not reach this stream")

        // Remote control: the web player pauses the phone. Only the phone's stream gets the command.
        val (code, _) = call("POST", "/api/playback/command", listener, """{"deviceId":"web-aaaaaaaa","deviceName":"Chrome","targetDeviceId":"phone-bbbbbbbb","action":"pause"}""")
        assertEquals(202, code)
        val command = phone.next("command")!!
        assertEquals("pause", command["action"]!!.jsonPrimitive.content)
        assertEquals("Chrome", command["fromDeviceName"]!!.jsonPrimitive.content)
        assertTrue(!web.receives("command", 500))
        assertTrue(!stranger.receives("command", 300))

        // Another user can't reach the listener's devices; bad commands are refused.
        assertEquals(409, call("POST", "/api/playback/command", other, """{"targetDeviceId":"phone-bbbbbbbb","action":"pause"}""").first)
        assertEquals(400, call("POST", "/api/playback/command", listener, """{"targetDeviceId":"phone-bbbbbbbb","action":"format"}""").first)
        assertEquals(400, call("POST", "/api/playback/command", listener, """{"targetDeviceId":"phone-bbbbbbbb","action":"seek"}""").first)
        assertEquals(401, call("POST", "/api/playback/command", null, """{"targetDeviceId":"phone-bbbbbbbb","action":"pause"}""").first)
        assertEquals(202, call("POST", "/api/playback/command", listener, """{"targetDeviceId":"phone-bbbbbbbb","action":"seek","positionMs":30000}""").first)
        assertEquals("30000", phone.next("command")!!["positionMs"]!!.jsonPrimitive.content)
    }

    @Test
    fun `a reconnecting device gets the current state first, and closed streams go offline`() {
        val token = login("listener", "listenpass")
        val phoneToken = login("listener", "listenpass")
        val first = open(token, "web-aaaaaaaa")
        assertNotNull(first.next("state"))
        first.close()

        // Once the server notices the stream is gone (at the next ping), commands to it are refused.
        val deadline = System.currentTimeMillis() + 5_000
        var offline = false
        while (!offline && System.currentTimeMillis() < deadline) {
            offline = call("POST", "/api/playback/command", phoneToken, """{"targetDeviceId":"web-aaaaaaaa","action":"pause"}""").first == 409
            if (!offline) Thread.sleep(100)
        }
        assertTrue(offline, "a closed stream should go offline")

        // Saves made while it was away are what it sees first when it comes back.
        save(phoneToken, "phone-bbbbbbbb", playing = true, positionMs = 1_000)
        save(phoneToken, "phone-bbbbbbbb", playing = false, positionMs = 64_000, takeover = false)
        val again = open(token, "web-aaaaaaaa")
        val state = again.next("state")!!["state"]!!.jsonObject
        assertEquals("phone-bbbbbbbb", state["deviceId"]!!.jsonPrimitive.content)
        assertEquals("64000", state["positionMs"]!!.jsonPrimitive.content)
        assertEquals("false", state["playing"]!!.jsonPrimitive.content)
        // Idle streams keep getting pings.
        assertTrue(again.receives("ping", 2_000))
    }

    @Test
    fun `signing out or revoking the session ends the stream`() {
        val token = login("listener", "listenpass")
        val other = login("listener", "listenpass")
        val stream = open(token, "web-aaaaaaaa")
        assertNotNull(stream.next("state"))
        assertEquals(200, call("POST", "/api/auth/logout", token, "{}").first)
        assertNotNull(stream.next("end", 3_000), "signing out should end the stream at once")

        // A session revoked elsewhere (admin, password change) ends at the next ping.
        val second = open(other, "phone-bbbbbbbb")
        assertNotNull(second.next("state"))
        store.deleteSessionsForUser("u-1")
        assertNotNull(second.next("end", 3_000), "a revoked session's stream should end")
        assertEquals(401, call("GET", "/api/playback", other).first)
    }
}
