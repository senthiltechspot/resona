package app.resona.playback

import app.resona.core.model.ProviderAccountId
import app.resona.core.model.TrackId
import app.resona.core.provider.PlaybackDevice
import app.resona.core.provider.SyncedPlayback
import app.resona.provider.ResonaServerProvider
import app.resona.server.ResonaServerClient
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest

/** The app's side of playback sync and per-device history, against a fake Resona Server. */
class PlaybackSyncSessionTest {
    private val server = MockWebServer()
    private val bodies = CopyOnWriteArrayList<Pair<String, JsonObject>>()

    /** What GET /api/playback answers; PUT answers 409 while [otherDeviceTookOver]. */
    @Volatile private var remoteState: String = """{"state":null}"""
    @Volatile private var otherDeviceTookOver = false
    @Volatile private var saveFails = false

    private val device = PlaybackDevice("android-test-device-1", "Pixel Test")

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.requestUrl!!.encodedPath
                val body = request.body.readUtf8()
                if (body.isNotEmpty() && path != "/api/auth/login") {
                    bodies += path to (Json.parseToJsonElement(body) as JsonObject)
                }
                return when {
                    path == "/api/auth/login" -> MockResponse().setBody("""{"token":"tok"}""")
                    path == "/api/history" -> MockResponse().setResponseCode(201).setBody("""{"id":7}""")
                    path == "/api/playback" && request.method == "GET" -> MockResponse().setBody(remoteState)
                    path == "/api/playback" && saveFails -> MockResponse().setResponseCode(503)
                    path == "/api/playback" && otherDeviceTookOver ->
                        MockResponse().setResponseCode(409).setBody("""{"error":"Playing on another device","deviceName":"Firefox on Linux","updatedAtMs":500}""")
                    path == "/api/playback" -> MockResponse().setBody("""{"updatedAtMs":100}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
    }

    @AfterTest fun stop() = server.shutdown()

    private fun provider() = ResonaServerProvider(
        client = ResonaServerClient(
            rawBaseUrl = server.url("/").toString().trimEnd('/'),
            username = "u-${System.nanoTime()}", // own token cache entry per test
            password = "pw",
            allowCleartext = true,
        ),
        accountId = ProviderAccountId("acct"),
        displayName = "Test",
        device = { device },
    )

    private val local = SyncedPlayback(
        deviceId = device.id, deviceName = device.name, trackId = "t1", positionMs = 42_000,
        playing = true, queue = listOf("t1", "t2"), queueIndex = 0,
    )

    @Test fun `plays are reported with this device and the listened time`() = runTest {
        provider().reportPlayback(TrackId("t1"), playedAtEpochMs = 0, completed = true, playedMs = 61_000, durationMs = 180_000)
        val (path, body) = bodies.single()
        assertEquals("/api/history", path)
        assertEquals("t1", body["trackId"]!!.jsonPrimitive.content)
        assertEquals("61000", body["playedMs"]!!.jsonPrimitive.content)
        assertEquals("Android", body["client"]!!.jsonPrimitive.content)
        assertEquals(device.id, body["deviceId"]!!.jsonPrimitive.content)
        assertEquals("Pixel Test", body["deviceName"]!!.jsonPrimitive.content)
    }

    @Test fun `starting here takes over, and a later takeover elsewhere pauses this device`() = runTest {
        var paused = 0
        val session = PlaybackSyncSession(provider(), snapshot = { local }, pause = { paused++ })

        session.onPlaybackStarted()
        val (_, first) = bodies.last()
        assertEquals("true", first["takeover"]!!.jsonPrimitive.content)
        assertEquals("t1", first["trackId"]!!.jsonPrimitive.content)
        assertEquals(100, session.lastSave)

        // The web player starts playing: this device's next routine save is refused.
        otherDeviceTookOver = true
        remoteState = """{"state":{"deviceId":"web-1234567890","deviceName":"Firefox on Linux","trackId":"t2","positionMs":5000,
            "playing":true,"queueIndex":1,"updatedAtMs":500,"queue":[{"id":"t1"},{"id":"t2"}]}}"""
        session.save()
        assertEquals("100", bodies.last().second["since"]!!.jsonPrimitive.content)
        assertEquals(1, paused)
        val bar = assertIs<SyncBar.PlayingElsewhere>(session.bar.value)
        assertEquals("Firefox on Linux", bar.state.deviceName)
        assertEquals("t2", bar.state.trackId)
        assertEquals(listOf("t1", "t2"), bar.state.queue)

        // Stepped aside: routine saves stop until playback starts here again.
        val before = bodies.size
        session.save()
        assertEquals(before, bodies.size)
    }

    @Test fun `idle devices are offered to continue, until dismissed`() = runTest {
        val session = PlaybackSyncSession(provider(), snapshot = { null }, pause = {})
        remoteState = """{"state":{"deviceId":"web-1234567890","deviceName":"Safari on iPad","trackId":"t2","positionMs":5000,
            "playing":false,"queueIndex":0,"updatedAtMs":300,"queue":[{"id":"t2"}]}}"""
        session.poll(playingHere = false)
        assertIs<SyncBar.ContinueFrom>(session.bar.value)

        session.dismiss()
        session.poll(playingHere = false)
        assertNull(session.bar.value)

        // "Playing" but not saved for minutes: the other player was closed mid-song.
        remoteState = remoteState.replace("\"playing\":false", "\"playing\":true").replace("\"updatedAtMs\":300", "\"updatedAtMs\":400")
        session.poll(playingHere = false)
        assertIs<SyncBar.ContinueFrom>(session.bar.value)
        session.dismiss()

        // Its own state never offers itself.
        remoteState = """{"state":{"deviceId":"${device.id}","trackId":"t2","positionMs":0,"playing":false,"queueIndex":0,"updatedAtMs":900,"queue":[]}}"""
        session.poll(playingHere = false)
        assertNull(session.bar.value)
    }

    @Test fun `another device's routine save doesn't stop a start the server hasn't accepted yet`() = runTest {
        var paused = 0
        val session = PlaybackSyncSession(provider(), snapshot = { local }, pause = { paused++ }, now = { 1_000 })
        val web = SyncedPlayback(
            deviceId = "web-1234567890", deviceName = "Firefox", trackId = "t2", positionMs = 0,
            playing = true, queue = listOf("t2"), queueIndex = 0, updatedAtMs = 900,
        )
        // Play is pressed here, but the claim doesn't get through (weak signal).
        saveFails = true
        session.onPlaybackStarted()
        session.onState(web, serverTimeMs = 1_000, playingHere = true)
        assertEquals(0, paused)
        assertNull(session.bar.value)

        // The next routine save repeats the claim; after that, a later start elsewhere wins as usual.
        saveFails = false
        session.save()
        assertEquals("true", bodies.last().second["takeover"]!!.jsonPrimitive.content)
        session.save()
        assertEquals("false", bodies.last().second["takeover"]!!.jsonPrimitive.content)
        session.onState(web, serverTimeMs = 1_000, playingHere = true)
        assertEquals(1, paused)
        assertIs<SyncBar.PlayingElsewhere>(session.bar.value)
    }

    @Test fun `continuing adds the time the other device kept playing`() {
        val session = PlaybackSyncSession(provider(), snapshot = { null }, pause = {}, now = { 20_000 })
        val playing = local.copy(playing = true, positionMs = 30_000, updatedAtMs = 10_000)
        assertEquals(40_000, session.resumePositionMs(playing, durationMs = 200_000))
        assertEquals(30_000, session.resumePositionMs(playing.copy(playing = false), durationMs = 200_000))
        // Nearly over: start the song again rather than play its last second.
        assertEquals(0, session.resumePositionMs(playing.copy(positionMs = 198_500), durationMs = 200_000))
    }
}
