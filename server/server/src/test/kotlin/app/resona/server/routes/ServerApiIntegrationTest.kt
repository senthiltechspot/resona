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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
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
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ServerApiIntegrationTest {

    private lateinit var tempDir: File
    private lateinit var mediaDir: File
    private lateinit var store: ServerStore
    private lateinit var sessions: SessionManager
    private val client = OkHttpClient()
    private var baseUrl: String = ""
    private var stopServer: (() -> Unit)? = null

    private fun minimalId3Mp3(title: String, artist: String, album: String): ByteArray {
        fun frame(id: String, text: String): ByteArray {
            val payload = byteArrayOf(0x03) + text.toByteArray(Charsets.UTF_8)
            val header = id.toByteArray(Charsets.ISO_8859_1) + byteArrayOf(
                ((payload.size shr 24) and 0xFF).toByte(),
                ((payload.size shr 16) and 0xFF).toByte(),
                ((payload.size shr 8) and 0xFF).toByte(),
                (payload.size and 0xFF).toByte(),
                0x00, 0x00,
            )
            return header + payload
        }
        val body = frame("TIT2", title) + frame("TPE1", artist) + frame("TALB", album)
        val size = body.size
        val syncSafe = byteArrayOf(
            ((size shr 21) and 0x7F).toByte(),
            ((size shr 14) and 0x7F).toByte(),
            ((size shr 7) and 0x7F).toByte(),
            (size and 0x7F).toByte(),
        )
        val id3Header = "ID3".toByteArray(Charsets.ISO_8859_1) + byteArrayOf(0x03, 0x00, 0x00) + syncSafe
        // Minimal MP3 MPEG-1 Layer III frame padding so file size is predictable.
        val audioPadding = ByteArray(512) { 0xFF.toByte() }
        return id3Header + body + audioPadding
    }

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("resona-server-it").toFile()
        mediaDir = File(tempDir, "media").apply { mkdirs() }
        val songFile = File(mediaDir, "song.mp3")
        songFile.writeBytes(minimalId3Mp3("Midnight City", "M83", "Hurry Up"))

        val dataDir = File(tempDir, "data")
        store = ServerStore(dataDir)
        sessions = SessionManager(store)
        val scanner = Scanner()
        store.createUser(ServerUser("admin-1", "admin", ServerUser.ROLE_ADMIN, 1L), BCrypt.hashpw("adminpass", BCrypt.gensalt()))
        val config = ServerConfig(host = "127.0.0.1", port = 0, dataDir = dataDir, scanRoots = listOf(ScanRoot.Local(mediaDir)), enableLinkImport = true)

        val server = embeddedServer(CIO, host = "127.0.0.1", port = 0) { }
        val api = ServerApi(store, sessions, scanner, config, ServerLog("test"), server.application)
        api.routes()
        store.replaceAll(scanner.scanRoots(api.allScanRoots))
        server.start(wait = false)
        val port = runBlocking { server.engine.resolvedConnectors().first().port }
        baseUrl = "http://127.0.0.1:$port"
        stopServer = { server.stop(100, 500) }
    }

    @After
    fun tearDown() {
        stopServer?.invoke()
        store.close()
        tempDir.deleteRecursively()
    }

    private fun login(username: String, password: String): Pair<Int, String?> {
        val body = """{"username":"$username","password":"$password"}""".toRequestBody("application/json".toMediaType())
        client.newCall(Request.Builder().url("$baseUrl/api/auth/login").post(body).build()).execute().use { r ->
            val text = r.body?.string().orEmpty()
            val tok = if (r.isSuccessful) Json.parseToJsonElement(text).jsonObject["token"]?.jsonPrimitive?.content else null
            return r.code to tok
        }
    }

    @Test
    fun `health, auth, library browse, search, range streaming, lyrics, upload, import guards, and users work`() {
        // 1. Health is public and identifies resona-server
        client.newCall(Request.Builder().url("$baseUrl/health").build()).execute().use { r ->
            assertEquals(200, r.code)
            assertTrue(r.body!!.string().contains("resona-server"))
        }

        // 2. Unauthenticated library call is rejected
        client.newCall(Request.Builder().url("$baseUrl/api/library/tracks").build()).execute().use { r ->
            assertEquals(401, r.code)
        }

        // 3. Login succeeds
        val (code, token) = login("admin", "adminpass")
        assertEquals(200, code)
        val authToken = token!!

        // 4. Library tracks preserve albumTitle after replaceAll, and search matches artist/album
        val tracksBody = client.newCall(
            Request.Builder().url("$baseUrl/api/library/tracks").header("Authorization", "Bearer $authToken").build(),
        ).execute().use { it.body!!.string() }
        val tracksJson = Json.parseToJsonElement(tracksBody).jsonArray
        assertEquals(1, tracksJson.size)
        val trackObj = tracksJson[0].jsonObject
        val trackId = trackObj["id"]!!.jsonPrimitive.content
        val albumId = trackObj["albumId"]!!.jsonPrimitive.content
        assertEquals("Hurry Up", trackObj["albumTitle"]!!.jsonPrimitive.content)

        client.newCall(
            Request.Builder().url("$baseUrl/api/library/album-tracks?albumId=$albumId")
                .header("Authorization", "Bearer $authToken").build(),
        ).execute().use { r ->
            assertEquals(200, r.code)
            assertTrue(r.body!!.string().contains("Midnight City"))
        }

        client.newCall(
            Request.Builder().url("$baseUrl/api/library/search?q=M83")
                .header("Authorization", "Bearer $authToken").build(),
        ).execute().use { r ->
            assertEquals(200, r.code)
            assertTrue(r.body!!.string().contains("Midnight City"))
        }

        // 5. Range streaming returns 206 with exact byte length, using a media token (the session
        //    token is no longer accepted in URLs).
        client.newCall(Request.Builder().url("$baseUrl/api/tracks/stream?id=$trackId&token=$authToken").build()).execute().use {
            assertEquals(401, it.code, "session tokens must not work as URL parameters")
        }
        val mediaToken = client.newCall(
            Request.Builder().url("$baseUrl/api/auth/media-token").header("Authorization", "Bearer $authToken").build(),
        ).execute().use { Json.parseToJsonElement(it.body!!.string()).jsonObject["token"]!!.jsonPrimitive.content }
        client.newCall(Request.Builder().url("$baseUrl/api/library/tracks?mt=$mediaToken").build()).execute().use {
            assertEquals(401, it.code, "media tokens only work on media routes")
        }
        client.newCall(
            Request.Builder().url("$baseUrl/api/tracks/stream?id=$trackId&mt=$mediaToken")
                .header("Range", "bytes=0-9").build(),
        ).execute().use { r ->
            assertEquals(206, r.code)
            assertEquals("bytes", r.header("Accept-Ranges"))
            assertEquals(10, r.body!!.bytes().size)
        }

        // 6. Lyrics PUT -> GET -> DELETE -> 404
        val lrcBody = """{"lrc":"[00:01.00]Waiting in a car"}""".toRequestBody("application/json".toMediaType())
        client.newCall(
            Request.Builder().url("$baseUrl/api/lyrics?trackId=$trackId")
                .header("Authorization", "Bearer $authToken").put(lrcBody).build(),
        ).execute().use { assertEquals(200, it.code) }

        client.newCall(
            Request.Builder().url("$baseUrl/api/lyrics?trackId=$trackId")
                .header("Authorization", "Bearer $authToken").get().build(),
        ).execute().use { r ->
            assertEquals(200, r.code)
            assertTrue(r.body!!.string().contains("Waiting in a car"))
        }

        client.newCall(
            Request.Builder().url("$baseUrl/api/lyrics?trackId=$trackId")
                .header("Authorization", "Bearer $authToken").delete().build(),
        ).execute().use { assertEquals(200, it.code) }

        client.newCall(
            Request.Builder().url("$baseUrl/api/lyrics?trackId=$trackId")
                .header("Authorization", "Bearer $authToken").get().build(),
        ).execute().use { assertEquals(404, it.code) }

        // 7. Upload rejects non-media and accepts valid audio
        client.newCall(
            Request.Builder().url("$baseUrl/api/tracks/upload?file=bad.txt")
                .header("Authorization", "Bearer $authToken")
                .post("not audio".toByteArray().toRequestBody()).build(),
        ).execute().use { assertEquals(400, it.code) }

        val mp3Bytes = minimalId3Mp3("Uploaded Song", "Artist B", "Album B")
        client.newCall(
            Request.Builder().url("$baseUrl/api/tracks/upload?file=../../evil.mp3")
                .header("Authorization", "Bearer $authToken")
                .post(mp3Bytes.toRequestBody()).build(),
        ).execute().use { r ->
            assertEquals(200, r.code)
            assertTrue(r.body!!.string().contains("evil.mp3"))
        }

        // 8. YouTube import rejects SSRF & flag injection
        for (badUrl in listOf("--exec=id", "file:///etc/passwd", "http://127.0.0.1:8169/health")) {
            client.newCall(
                Request.Builder().url("$baseUrl/api/tracks/import?url=$badUrl")
                    .header("Authorization", "Bearer $authToken")
                    .post(ByteArray(0).toRequestBody()).build(),
            ).execute().use { assertEquals(400, it.code, "Should reject $badUrl") }
        }

        // 9. User management: create user, reset password revokes existing token, self-delete blocked
        val createBody = """{"username":"bob","password":"pw1","role":"user"}""".toRequestBody("application/json".toMediaType())
        val bobId = client.newCall(
            Request.Builder().url("$baseUrl/api/users").header("Authorization", "Bearer $authToken").post(createBody).build(),
        ).execute().use { r ->
            assertEquals(201, r.code)
            Json.parseToJsonElement(r.body!!.string()).jsonObject["id"]!!.jsonPrimitive.content
        }
        val (bobLoginCode, bobToken) = login("bob", "pw1")
        assertEquals(200, bobLoginCode)

        val resetBody = """{"password":"pw2"}""".toRequestBody("application/json".toMediaType())
        client.newCall(
            Request.Builder().url("$baseUrl/api/users/$bobId/password").header("Authorization", "Bearer $authToken").post(resetBody).build(),
        ).execute().use { assertEquals(204, it.code) }

        // Old token must be invalidated immediately after password reset
        client.newCall(
            Request.Builder().url("$baseUrl/api/auth/me").header("Authorization", "Bearer $bobToken").build(),
        ).execute().use { assertEquals(401, it.code) }

        // Cannot delete self
        client.newCall(
            Request.Builder().url("$baseUrl/api/users/admin-1").header("Authorization", "Bearer $authToken").delete().build(),
        ).execute().use { assertEquals(400, it.code) }
    }

    private fun call(method: String, path: String, token: String?, body: String? = null, bytes: ByteArray? = null): Pair<Int, String> {
        val b = Request.Builder().url("$baseUrl$path")
        if (token != null) b.header("Authorization", "Bearer $token")
        val reqBody = when {
            bytes != null -> bytes.toRequestBody("application/octet-stream".toMediaType())
            body != null -> body.toRequestBody("application/json".toMediaType())
            else -> null
        }
        b.method(method, reqBody ?: if (method == "POST" || method == "PUT") ByteArray(0).toRequestBody() else null)
        client.newCall(b.build()).execute().use { r -> return r.code to r.body?.string().orEmpty() }
    }

    @Test
    fun `play history, analytics and thumbnail uploads work and stay per user`() {
        store.createUser(ServerUser("u-1", "listener", ServerUser.ROLE_USER, 2L), BCrypt.hashpw("listenpass", BCrypt.gensalt()))
        store.createUser(ServerUser("u-2", "other", ServerUser.ROLE_USER, 3L), BCrypt.hashpw("otherpass", BCrypt.gensalt()))
        val listener = login("listener", "listenpass").second!!
        val other = login("other", "otherpass").second!!
        val admin = login("admin", "adminpass").second!!
        val trackId = store.tracks().first().id
        val tid = Json.encodeToString(kotlinx.serialization.json.JsonPrimitive.serializer(), kotlinx.serialization.json.JsonPrimitive(trackId))

        // Reporting needs a session and a real track.
        assertEquals(401, call("POST", "/api/history", null, """{"trackId":$tid,"playedMs":6000}""").first)
        assertEquals(404, call("POST", "/api/history", listener, """{"trackId":"nope","playedMs":6000}""").first)
        val (created, createdBody) = call("POST", "/api/history", listener, """{"trackId":$tid,"playedMs":6000,"durationMs":200000,"client":"Web"}""")
        assertEquals(201, created)
        val playId = Json.parseToJsonElement(createdBody).jsonObject["id"]!!.jsonPrimitive.content.toLong()

        // Updates only reach the owner's play; played time never goes past the track length + slack.
        assertEquals(200, call("POST", "/api/history", listener, """{"id":$playId,"trackId":$tid,"playedMs":9999999,"durationMs":200000,"completed":true}""").first)
        assertEquals(404, call("POST", "/api/history", other, """{"id":$playId,"trackId":$tid,"playedMs":1}""").first)

        val mine = Json.parseToJsonElement(call("GET", "/api/history", listener).second).jsonArray
        assertEquals(1, mine.size)
        val entry = mine[0].jsonObject
        assertEquals("Midnight City", entry["title"]!!.jsonPrimitive.content)
        assertEquals("260000", entry["playedMs"]!!.jsonPrimitive.content)
        assertEquals("true", entry["completed"]!!.jsonPrimitive.content)
        assertEquals(trackId, entry["track"]!!.jsonObject["id"]!!.jsonPrimitive.content)
        assertEquals(0, Json.parseToJsonElement(call("GET", "/api/history", other).second).jsonArray.size)

        // Analytics and the play log are admin-only.
        assertEquals(403, call("GET", "/api/admin/analytics", listener).first)
        assertEquals(403, call("GET", "/api/admin/history", listener).first)
        val an = Json.parseToJsonElement(call("GET", "/api/admin/analytics?days=7", admin).second).jsonObject
        val totals = an["totals"]!!.jsonObject
        assertEquals("1", totals["plays"]!!.jsonPrimitive.content)
        assertEquals("1", totals["activeUsers"]!!.jsonPrimitive.content)
        assertEquals(7, an["perDay"]!!.jsonArray.size)
        assertEquals(24, an["byHour"]!!.jsonArray.size)
        assertEquals("Midnight City", an["topTracks"]!!.jsonArray[0].jsonObject["title"]!!.jsonPrimitive.content)
        assertEquals("listener", an["topUsers"]!!.jsonArray[0].jsonObject["username"]!!.jsonPrimitive.content)
        val filtered = Json.parseToJsonElement(call("GET", "/api/admin/analytics?userId=u-2", admin).second).jsonObject
        assertEquals("0", filtered["totals"]!!.jsonObject["plays"]!!.jsonPrimitive.content)
        val log = Json.parseToJsonElement(call("GET", "/api/admin/history", admin).second).jsonArray
        assertEquals("listener", log[0].jsonObject["username"]!!.jsonPrimitive.content)

        // Thumbnail uploads: anyone signed in fills a missing one, only admins replace it, images only.
        val png = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte()) + ByteArray(64)
        val q = "/api/thumbnails?trackId=" + java.net.URLEncoder.encode(trackId, "UTF-8")
        assertEquals(401, call("PUT", q, null, bytes = png).first)
        assertEquals(415, call("PUT", q, listener, bytes = "not an image".toByteArray()).first)
        assertEquals(200, call("PUT", q, listener, bytes = png).first)
        assertEquals(409, call("PUT", q, other, bytes = png).first)
        assertEquals(200, call("PUT", q, admin, bytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte()) + ByteArray(64)).first)
        assertEquals("image/jpeg", store.thumbnail(trackId)!!.mimeType)
        assertEquals(413, call("PUT", q, admin, bytes = png + ByteArray(ServerApi.MAX_THUMBNAIL_BYTES)).first)

        // Removing history: one entry, then everything; deleting a user removes their plays.
        assertEquals(404, call("DELETE", "/api/history/$playId", other).first)
        assertEquals(200, call("DELETE", "/api/history/$playId", listener).first)
        call("POST", "/api/history", listener, """{"trackId":$tid,"playedMs":7000}""")
        call("POST", "/api/history", other, """{"trackId":$tid,"playedMs":7000}""")
        assertEquals(200, call("DELETE", "/api/history", listener).first)
        assertEquals(0, Json.parseToJsonElement(call("GET", "/api/history", listener).second).jsonArray.size)
        store.deleteUser("u-2")
        assertEquals(0, store.playHistory(null, 50).size)
    }

    @Test
    fun `web pages load versioned assets that are cached for good, others revalidate`() {
        val page = call("GET", "/dashboard", null).second
        val url = Regex("""/web/js/dashboard\.js\?v=[a-z0-9]+""").find(page)?.value
        assertTrue(url != null, "dashboard.js should carry a version stamp")
        fun cacheControl(path: String) = client.newCall(Request.Builder().url("$baseUrl$path").build()).execute().use { it.header("Cache-Control") }
        assertEquals("public, max-age=31536000, immutable", cacheControl(url))
        assertEquals("no-cache", cacheControl("/web/js/dashboard.js"))
        assertEquals("no-cache", cacheControl("/web/js/dashboard.js?v=old"))
        assertTrue(Regex("""/web/js/sync\.js\?v=""").containsMatchIn(call("GET", "/", null).second))
    }

    @Test
    fun `the web player installs as an app - manifest and icons are served without signing in`() {
        for (page in listOf("/", "/dashboard")) {
            assertTrue("""<link rel="manifest" href="/web/manifest.webmanifest" />""" in call("GET", page, null).second, page)
        }
        fun type(path: String) = client.newCall(Request.Builder().url("$baseUrl$path").build()).execute().use { it.code to it.header("Content-Type") }
        assertEquals(200 to "application/manifest+json", type("/web/manifest.webmanifest"))
        val manifest = Json.parseToJsonElement(call("GET", "/web/manifest.webmanifest", null).second).jsonObject
        assertEquals("/", manifest.getValue("scope").jsonPrimitive.content)
        assertEquals("standalone", manifest.getValue("display").jsonPrimitive.content)
        val icons = manifest.getValue("icons").jsonArray.map { it.jsonObject.getValue("src").jsonPrimitive.content }
        assertEquals(3, icons.size)
        for (icon in icons + "/web/apple-touch-icon.png") assertEquals(200 to "image/png", type(icon), icon)
    }

    @Test
    fun `plays are recorded per device and playback syncs between a user's devices`() {
        store.createUser(ServerUser("u-1", "listener", ServerUser.ROLE_USER, 2L), BCrypt.hashpw("listenpass", BCrypt.gensalt()))
        store.createUser(ServerUser("u-2", "other", ServerUser.ROLE_USER, 3L), BCrypt.hashpw("otherpass", BCrypt.gensalt()))
        val listener = login("listener", "listenpass").second!!
        val other = login("other", "otherpass").second!!
        val admin = login("admin", "adminpass").second!!
        val trackId = store.tracks().first().id
        val tid = Json.encodeToString(kotlinx.serialization.json.JsonPrimitive.serializer(), kotlinx.serialization.json.JsonPrimitive(trackId))

        // History per device: own devices for the user, everyone's for the admin; bad ids are dropped.
        call("POST", "/api/history", listener, """{"trackId":$tid,"playedMs":6000,"deviceId":"web-aaaaaaaa","deviceName":"Chrome on macOS"}""")
        call("POST", "/api/history", listener, """{"trackId":$tid,"playedMs":7000,"deviceId":"phone-bbbbbbbb","deviceName":"Pixel 8","client":"Android"}""")
        call("POST", "/api/history", listener, """{"trackId":$tid,"playedMs":8000,"deviceId":"bad id!"}""")
        call("POST", "/api/history", other, """{"trackId":$tid,"playedMs":9000,"deviceId":"web-cccccccc"}""")
        val devices = Json.parseToJsonElement(call("GET", "/api/history/devices", listener).second).jsonArray
        assertEquals(setOf("web-aaaaaaaa", "phone-bbbbbbbb", ""), devices.map { it.jsonObject["deviceId"]!!.jsonPrimitive.content }.toSet())
        val phone = Json.parseToJsonElement(call("GET", "/api/history?deviceId=phone-bbbbbbbb", listener).second).jsonArray
        assertEquals(1, phone.size)
        assertEquals("Pixel 8", phone[0].jsonObject["deviceName"]!!.jsonPrimitive.content)
        assertEquals(0, Json.parseToJsonElement(call("GET", "/api/history?deviceId=web-cccccccc", listener).second).jsonArray.size)
        assertEquals(403, call("GET", "/api/admin/history/devices", listener).first)
        assertEquals(4, Json.parseToJsonElement(call("GET", "/api/admin/history/devices", admin).second).jsonArray.size)
        assertEquals(1, Json.parseToJsonElement(call("GET", "/api/admin/history?userId=u-1&deviceId=web-aaaaaaaa", admin).second).jsonArray.size)

        // Playback sync: nothing yet, then one device saves and another reads it.
        assertEquals(401, call("GET", "/api/playback", null).first)
        assertTrue(Json.parseToJsonElement(call("GET", "/api/playback", listener).second).jsonObject["state"] is kotlinx.serialization.json.JsonNull)
        assertEquals(400, call("PUT", "/api/playback", listener, """{"deviceId":"no","trackId":$tid}""").first)
        assertEquals(404, call("PUT", "/api/playback", listener, """{"deviceId":"web-aaaaaaaa","trackId":"nope"}""").first)
        val (saved, savedBody) = call("PUT", "/api/playback", listener, """{"deviceId":"web-aaaaaaaa","deviceName":"Chrome","trackId":$tid,"positionMs":42000,"playing":true,"queue":[$tid,$tid],"queueIndex":1,"takeover":true}""")
        assertEquals(200, saved)
        val webSavedAt = Json.parseToJsonElement(savedBody).jsonObject["updatedAtMs"]!!.jsonPrimitive.content.toLong()
        val state = Json.parseToJsonElement(call("GET", "/api/playback", listener).second).jsonObject["state"]!!.jsonObject
        assertEquals("Chrome", state["deviceName"]!!.jsonPrimitive.content)
        assertEquals("42000", state["positionMs"]!!.jsonPrimitive.content)
        assertEquals(2, state["queue"]!!.jsonArray.size)
        assertEquals("Midnight City", state["track"]!!.jsonObject["title"]!!.jsonPrimitive.content)
        // Other users never see it.
        assertTrue(Json.parseToJsonElement(call("GET", "/api/playback", other).second).jsonObject["state"] is kotlinx.serialization.json.JsonNull)

        // The phone takes over; the browser's routine save is then refused until it takes over again.
        Thread.sleep(5)
        assertEquals(200, call("PUT", "/api/playback", listener, """{"deviceId":"phone-bbbbbbbb","trackId":$tid,"positionMs":1000,"playing":true,"takeover":true}""").first)
        assertEquals(409, call("PUT", "/api/playback", listener, """{"deviceId":"web-aaaaaaaa","trackId":$tid,"positionMs":52000,"playing":true,"since":$webSavedAt}""").first)
        assertEquals(200, call("PUT", "/api/playback", listener, """{"deviceId":"phone-bbbbbbbb","trackId":$tid,"positionMs":2000,"playing":true}""").first)
        assertEquals(200, call("PUT", "/api/playback", listener, """{"deviceId":"web-aaaaaaaa","trackId":$tid,"positionMs":3000,"playing":true,"takeover":true}""").first)
        val now = Json.parseToJsonElement(call("GET", "/api/playback", listener).second).jsonObject["state"]!!.jsonObject
        assertEquals("web-aaaaaaaa", now["deviceId"]!!.jsonPrimitive.content)

        store.deleteUser("u-1")
        assertNull(store.playbackState("u-1"))
    }

    @Test
    fun `edited track details survive rescans and can be restored, admin only`() {
        store.createUser(ServerUser("u-1", "listener", ServerUser.ROLE_USER, 2L), BCrypt.hashpw("listenpass", BCrypt.gensalt()))
        val listener = login("listener", "listenpass").second!!
        val admin = login("admin", "adminpass").second!!
        val trackId = store.tracks().first().id
        val q = "/api/tracks/details?trackId=" + java.net.URLEncoder.encode(trackId, "UTF-8")
        val edit = """{"title":"Midnight City (Live)","artistName":"M83 & Friends","albumTitle":"Live Sessions","year":2012}"""

        assertEquals(401, call("PUT", q, null, edit).first)
        assertEquals(403, call("PUT", q, listener, edit).first)
        assertEquals(403, call("GET", q, listener).first)
        assertEquals(404, call("PUT", "/api/tracks/details?trackId=nope", admin, edit).first)
        assertEquals(400, call("PUT", q, admin, """{"title":"  "}""").first)
        assertEquals(400, call("PUT", q, admin, """{"title":"x","year":99}""").first)
        assertEquals(400, call("PUT", q, admin, """{"title":"${"x".repeat(301)}"}""").first)

        val (code, body) = call("PUT", q, admin, edit)
        assertEquals(200, code)
        val saved = Json.parseToJsonElement(body).jsonObject
        assertEquals("Midnight City (Live)", saved["title"]!!.jsonPrimitive.content)
        assertEquals("true", saved["edited"]!!.jsonPrimitive.content)

        fun current() = store.track(trackId)!!
        assertEquals("M83 & Friends", current().artistName)
        assertEquals("Live Sessions", current().albumTitle)
        assertEquals(2012, current().year)
        // The new artist and album exist in the library; the old ones are gone with no songs left.
        assertTrue(store.artists().any { it.name == "M83 & Friends" })
        assertTrue(store.artists().none { it.name == "M83" })

        // A rescan reads the untouched file again but keeps the edit.
        store.replaceAll(Scanner().scanRoots(listOf(ScanRoot.Local(mediaDir))))
        assertEquals("Midnight City (Live)", current().title)
        assertEquals("Live Sessions", current().albumTitle)
        assertEquals("true", Json.parseToJsonElement(call("GET", q, admin).second).jsonObject["edited"]!!.jsonPrimitive.content)

        // An empty album takes the song out of its album; an empty artist becomes "Unknown artist".
        call("PUT", q, admin, """{"title":"Midnight City","artistName":"","albumTitle":""}""")
        assertEquals(null, current().albumTitle?.takeIf { it.isNotEmpty() })
        assertEquals("Unknown artist", current().artistName)

        // Restoring brings back what the file says.
        assertEquals(403, call("DELETE", q, listener).first)
        val restored = Json.parseToJsonElement(call("DELETE", q, admin).second).jsonObject
        assertEquals("false", restored["edited"]!!.jsonPrimitive.content)
        assertEquals("Midnight City", current().title)
        assertEquals("M83", current().artistName)
        assertEquals("Hurry Up", current().albumTitle)
        assertEquals(null, store.trackOverride(trackId))

        // Artwork search/apply/preview are admin-only, and the preview only takes known sources.
        assertEquals(403, call("GET", "/api/artwork/search?trackId=" + java.net.URLEncoder.encode(trackId, "UTF-8"), listener).first)
        assertEquals(403, call("POST", "/api/artwork/apply", listener, """{"trackId":"x","source":"coverart","id":"x"}""").first)
        assertEquals(404, call("GET", "/api/artwork/preview?source=http&id=" + java.net.URLEncoder.encode("http://127.0.0.1/", "UTF-8"), admin).first)
        assertEquals(404, call("GET", "/api/artwork/preview?source=youtube&id=..%2F..%2Fetc", admin).first)
        assertEquals(403, call("DELETE", "/api/thumbnails?trackId=" + java.net.URLEncoder.encode(trackId, "UTF-8"), listener).first)
        assertEquals(200, call("DELETE", "/api/thumbnails?trackId=" + java.net.URLEncoder.encode(trackId, "UTF-8"), admin).first)
    }

    @Test
    fun `concurrent store reads and writes do not fail with SQLITE_BUSY`() = runBlocking {
        val (code, token) = login("admin", "adminpass")
        assertEquals(200, code)
        val results = (1..16).map { idx ->
            async(Dispatchers.IO) {
                if (idx % 2 == 0) {
                    client.newCall(
                        Request.Builder().url("$baseUrl/api/library/tracks")
                            .header("Authorization", "Bearer $token").build(),
                    ).execute().use { it.code }
                } else {
                    val body = """{"lrc":"Line $idx"}""".toRequestBody("application/json".toMediaType())
                    val tid = store.tracks().first().id
                    client.newCall(
                        Request.Builder().url("$baseUrl/api/lyrics?trackId=$tid")
                            .header("Authorization", "Bearer $token").put(body).build(),
                    ).execute().use { it.code }
                }
            }
        }.awaitAll()
        assertTrue(results.all { it == 200 }, "Expected all 200s under concurrency, got $results")
        assertNotEquals(0, store.tracks().size)
    }

    private fun call(method: String, path: String, token: String?, json: String? = null): Pair<Int, String> {
        val body = json?.toRequestBody("application/json".toMediaType())
        val builder = Request.Builder().url("$baseUrl$path").method(method, body ?: if (method == "POST") "".toRequestBody() else null)
        if (token != null) builder.header("Authorization", "Bearer $token")
        client.newCall(builder.build()).execute().use { r -> return r.code to r.body?.string().orEmpty() }
    }

    @Test
    fun `admin dashboard endpoints report status, guard roles, manage sessions and log activity`() {
        val admin = login("admin", "adminpass").second!!

        // Non-admins are refused; admins get the overview with library and lyrics counts.
        assertEquals(201, call("POST", "/api/users", admin, """{"username":"kavin","password":"kavinpass1"}""").first)
        val user = login("kavin", "kavinpass1").second!!
        assertEquals(403, call("GET", "/api/admin/overview", user).first)
        assertEquals(401, call("GET", "/api/admin/overview", null).first)
        val (ovCode, ovBody) = call("GET", "/api/admin/overview", admin)
        assertEquals(200, ovCode)
        val overview = Json.parseToJsonElement(ovBody).jsonObject
        assertEquals(1, overview["library"]!!.jsonObject["tracks"]!!.jsonPrimitive.content.toInt())
        assertEquals(0, overview["library"]!!.jsonObject["withLyrics"]!!.jsonPrimitive.content.toInt())
        assertEquals(2, overview["users"]!!.jsonObject["total"]!!.jsonPrimitive.content.toInt())

        // Library health: the one song has no lyrics until some are saved; players see the flag too.
        val trackId = store.tracks().first().id
        var lib = Json.parseToJsonElement(call("GET", "/api/admin/library?filter=missing-lyrics", admin).second).jsonObject
        assertEquals(1, lib["total"]!!.jsonPrimitive.content.toInt())
        assertEquals(200, call("PUT", "/api/lyrics?trackId=$trackId", user, """{"lrc":"[00:01.00]Waiting in a car"}""").first)
        lib = Json.parseToJsonElement(call("GET", "/api/admin/library?filter=missing-lyrics", admin).second).jsonObject
        assertEquals(0, lib["total"]!!.jsonPrimitive.content.toInt())
        assertTrue(call("GET", "/api/library/tracks", user).second.contains("\"lyrics\":\"synced\""))

        // Roles: the last admin cannot be demoted; a promoted user can be demoted again.
        assertEquals(400, call("POST", "/api/users/admin-1/role", admin, """{"role":"user"}""").first)
        val kavinId = store.userByUsername("kavin")!!.id
        assertEquals(200, call("POST", "/api/users/$kavinId/role", admin, """{"role":"admin"}""").first)
        assertEquals(200, call("POST", "/api/users/$kavinId/role", admin, """{"role":"user"}""").first)

        // Sessions: listed with this device marked, revocable by short id, and revoked tokens stop working.
        val sessions = Json.parseToJsonElement(call("GET", "/api/admin/sessions", admin).second).jsonArray
        assertEquals(2, sessions.size)
        assertTrue(sessions.any { it.jsonObject["current"]!!.jsonPrimitive.content == "true" })
        val kavinSession = sessions.first { it.jsonObject["username"]!!.jsonPrimitive.content == "kavin" }
        val shortId = kavinSession.jsonObject["id"]!!.jsonPrimitive.content
        assertEquals(16, shortId.length)
        assertEquals(200, call("DELETE", "/api/admin/sessions/$shortId", admin).first)
        assertEquals(401, call("GET", "/api/library/tracks", user).first)

        // Self-service password change checks the current password and the minimum length.
        val again = login("kavin", "kavinpass1").second!!
        assertEquals(403, call("POST", "/api/auth/password", again, """{"currentPassword":"nope","newPassword":"longenough1"}""").first)
        assertEquals(400, call("POST", "/api/auth/password", again, """{"currentPassword":"kavinpass1","newPassword":"short"}""").first)
        assertEquals(200, call("POST", "/api/auth/password", again, """{"currentPassword":"kavinpass1","newPassword":"longenough1"}""").first)
        assertEquals(200, login("kavin", "longenough1").first)

        // Jobs with nothing to do don't start; activity records what happened, without secrets.
        val job = Json.parseToJsonElement(call("POST", "/api/admin/jobs/lyrics", admin).second).jsonObject
        assertEquals("false", job["started"]!!.jsonPrimitive.content)
        val activity = call("GET", "/api/admin/activity", admin).second
        assertTrue(activity.contains("Edited lyrics"))
        assertTrue(activity.contains("Changed their password"))
        assertTrue(!activity.contains("longenough1") && !activity.contains("kavinpass1"))

        // Media tokens die with their session: after logout the stream URL stops working.
        val mt = Json.parseToJsonElement(call("GET", "/api/auth/media-token", again).second).jsonObject["token"]!!.jsonPrimitive.content
        val streamPath = "/api/tracks/stream?id=" + java.net.URLEncoder.encode(trackId, "UTF-8") + "&mt=" + mt
        assertEquals(200, call("GET", streamPath, null).first)

        // Logout ends the current session.
        assertEquals(200, call("POST", "/api/auth/logout", again).first)
        assertEquals(401, call("GET", "/api/auth/me", again).first)
        assertEquals(401, call("GET", streamPath, null).first)
    }
}
