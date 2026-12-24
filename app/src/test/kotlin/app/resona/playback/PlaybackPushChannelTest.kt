package app.resona.playback

import app.resona.core.model.ProviderAccountId
import app.resona.core.provider.PlaybackDevice
import app.resona.core.provider.PlaybackEvent
import app.resona.core.provider.RemotePlaybackAction
import app.resona.provider.ResonaServerProvider
import app.resona.server.ResonaServerClient
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest

/** The live playback stream on the app's side: auth, reconnects with backoff, live bar, commands, fallback. */
class PlaybackPushChannelTest {
    private val server = MockWebServer()
    private val streamRequests = CopyOnWriteArrayList<RecordedRequest>()
    private val polls = AtomicInteger()
    private val connects = AtomicInteger()

    /** What each connect to the stream answers, by attempt (1-based); past the end: the last one. */
    @Volatile private var streamAnswers: List<() -> MockResponse> = emptyList()

    private val device = PlaybackDevice("android-test-device-1", "Pixel Test")

    private val stateFrame = """event: hello
data: {"deviceId":"android-test-device-1","heartbeatMs":20000,"serverTimeMs":1000}

event: state
data: {"state":{"deviceId":"web-1234567890","deviceName":"Firefox on Linux","trackId":"t2","positionMs":5000,"playing":true,"queueIndex":0,"updatedAtMs":1000,"track":{"id":"t2","title":"Midnight City","artistName":"M83","durationMs":240000},"queue":[{"id":"t2"}]},"serverTimeMs":1000}

event: devices
data: {"devices":[{"deviceId":"web-1234567890","deviceName":"Firefox on Linux"},{"deviceId":"android-test-device-1","deviceName":"Pixel Test"}],"serverTimeMs":1000}

event: command
data: {"action":"pause","targetDeviceId":"android-test-device-1","fromDeviceName":"Firefox on Linux","serverTimeMs":1000}

"""

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.requestUrl!!.encodedPath
                return when {
                    path == "/api/auth/login" -> MockResponse().setBody("""{"token":"tok-secret"}""")
                    path == "/api/playback/events" -> {
                        streamRequests += request
                        val n = connects.incrementAndGet()
                        streamAnswers.getOrElse(n - 1) { streamAnswers.last() }()
                    }
                    path == "/api/playback" && request.method == "GET" -> {
                        polls.incrementAndGet()
                        MockResponse().setBody("""{"state":null}""")
                    }
                    path == "/api/playback/command" -> MockResponse().setResponseCode(409).setBody("""{"error":"That device is offline"}""")
                    else -> MockResponse().setBody("""{"updatedAtMs":100}""")
                }
            }
        }
        server.start()
    }

    @AfterTest fun stop() = server.shutdown()

    private fun provider() = ResonaServerProvider(
        client = ResonaServerClient(
            rawBaseUrl = server.url("/").toString().trimEnd('/'),
            username = "u-${System.nanoTime()}",
            password = "pw",
            allowCleartext = true,
        ),
        accountId = ProviderAccountId("acct"),
        displayName = "Test",
        device = { device },
    )

    private fun sse(body: String) = MockResponse().setHeader("Content-Type", "text/event-stream").setBody(body)

    @Test fun `connects with the session header, retries with backoff, and shows the other device live`() = runBlocking {
        // First attempt fails (server restarting), the second streams, then the stream ends.
        streamAnswers = listOf({ MockResponse().setResponseCode(503) }, { sse(stateFrame) })
        val provider = provider()
        var paused = 0
        val session = PlaybackSyncSession(provider, snapshot = { null }, pause = { paused++ }, now = { 1_000 })
        val commands = CopyOnWriteArrayList<PlaybackEvent.Command>()
        var barAtCommand: SyncBar? = null
        val sleeps = CopyOnWriteArrayList<Long>()
        val channel = PlaybackPushChannel(
            provider, session, playingHere = { false }, onCommand = { barAtCommand = session.bar.value; commands += it },
            random = { 0.5 }, sleep = { sleeps += it; delay(5) },
        )
        val job = launch(Dispatchers.Default) { channel.run() }
        withTimeout(5_000) { while (commands.isEmpty()) delay(10) }

        // The session token travels in the Authorization header only, never in the URL.
        val first = streamRequests.first()
        assertEquals("Bearer tok-secret", first.getHeader("Authorization"))
        assertFalse(first.requestUrl.toString().contains("tok-secret"))
        assertEquals(device.id, first.requestUrl!!.queryParameter("deviceId"))
        // Backoff before the retry: 1 s (with jitter at its midpoint).
        assertEquals(1_000L, sleeps.first())

        // While connected the other device is online, so it can be controlled from here.
        val bar = assertIs<SyncBar.PlayingElsewhere>(barAtCommand)
        assertTrue(bar.controllable)
        assertEquals("Midnight City", bar.state.title)
        assertEquals("M83", bar.state.artist)
        assertEquals(240_000, bar.state.durationMs)
        // The test server repeats the frames on every reconnect, so a second copy may already be here.
        val command = commands.first()
        assertEquals(RemotePlaybackAction.Pause, command.action)
        assertEquals("Firefox on Linux", command.fromDeviceName)
        assertEquals(0, paused)

        // The stream ended: it reconnects (again with backoff) and gets the state again first.
        withTimeout(5_000) { while (connects.get() < 3) delay(10) }
        job.cancel()
    }

    @Test fun `backoff doubles up to 30 seconds`() {
        val channel = PlaybackPushChannel(
            provider(), PlaybackSyncSession(provider(), snapshot = { null }, pause = {}),
            playingHere = { false }, onCommand = {}, random = { 0.5 },
        )
        assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L, 16_000L, 30_000L, 30_000L), (1..7).map { channel.backoffMs(it) })
    }

    @Test fun `a server without the stream is read now and then instead`() = runBlocking {
        streamAnswers = listOf({ MockResponse().setResponseCode(404) })
        val provider = provider()
        val session = PlaybackSyncSession(provider, snapshot = { null }, pause = {})
        val channel = PlaybackPushChannel(provider, session, playingHere = { false }, onCommand = {}, sleep = { delay(5) })
        val job = launch(Dispatchers.Default) { channel.run() }
        withTimeout(5_000) { while (polls.get() < 3) delay(10) }
        job.cancel()
        // It tried the stream once and then stopped asking.
        assertEquals(1, connects.get())
        assertNull(session.bar.value)
    }

    @Test fun `another device taking over pauses this one at once`() = runBlocking {
        streamAnswers = listOf({ sse(stateFrame) }, { MockResponse().setResponseCode(503) })
        val provider = provider()
        var paused = 0
        val session = PlaybackSyncSession(provider, snapshot = { null }, pause = { paused++ }, now = { 1_000 })
        val channel = PlaybackPushChannel(provider, session, playingHere = { true }, onCommand = {}, sleep = { delay(5) })
        val job = launch(Dispatchers.Default) { channel.run() }
        withTimeout(5_000) { while (session.bar.value == null) delay(10) }
        job.cancel()
        assertEquals(1, paused)
        assertIs<SyncBar.PlayingElsewhere>(session.bar.value)
        // Commands to a device that went offline are reported as such.
        assertEquals(RemoteCommandResult.Offline, session.sendCommand(RemotePlaybackAction.Pause))
    }
}
