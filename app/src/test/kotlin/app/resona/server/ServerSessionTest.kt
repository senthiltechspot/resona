package app.resona.server

import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest

/** Sessions kept across launches, and media tokens that stay valid inside old stream URLs. */
class ServerSessionTest {
    private val server = MockWebServer()
    private val logins = AtomicInteger()
    private val mediaTokens = AtomicInteger()
    private val streamed = CopyOnWriteArrayList<String?>()
    @Volatile private var validSession = "s1"
    @Volatile private var validMedia = "m1"

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl!!
                val authorized = request.getHeader("Authorization") == "Bearer $validSession"
                return when (url.encodedPath) {
                    "/api/auth/login" -> { logins.incrementAndGet(); MockResponse().setBody("""{"token":"$validSession"}""") }
                    "/api/auth/media-token" -> if (!authorized) MockResponse().setResponseCode(401) else {
                        mediaTokens.incrementAndGet()
                        MockResponse().setBody("""{"token":"$validMedia","expiresAtMs":${System.currentTimeMillis() + 12 * 3_600_000L}}""")
                    }
                    "/api/tracks/stream" -> {
                        val mt = url.queryParameter("mt")
                        streamed += mt
                        MockResponse().setResponseCode(if (mt == validMedia) 200 else 401).setBody("music")
                    }
                    else -> if (authorized) MockResponse().setBody("[]") else MockResponse().setResponseCode(401)
                }
            }
        }
        server.start()
    }

    @AfterTest fun stop() = server.shutdown()

    private val base = server.url("/").toString().trimEnd('/')

    private class Memory : SessionStore {
        val saved = HashMap<String, String>()
        override fun load(key: String) = saved[key]
        override fun save(key: String, token: String) { saved[key] = token }
    }

    private fun client(user: String, sessions: SessionStore? = null) =
        ResonaServerClient(rawBaseUrl = base, username = user, password = "pw", allowCleartext = true, sessions = sessions)

    @Test fun `a kept session is used instead of signing in again`() = runBlocking {
        val user = "u-${System.nanoTime()}"
        val memory = Memory().apply { save("$base|$user", "s1") }
        client(user, memory).albums()
        assertEquals(0, logins.get())
    }

    @Test fun `an expired session is replaced once however many calls it refuses`() = runBlocking {
        val user = "u-${System.nanoTime()}"
        val memory = Memory().apply { save("$base|$user", "old") }
        val c = client(user, memory)
        List(8) { async(Dispatchers.IO) { c.albums() } }.awaitAll()
        assertEquals(1, logins.get())
        assertEquals("s1", memory.saved["$base|$user"])
    }

    @Test fun `an old stream url plays with a fresh token after the server forgot the old one`() = runBlocking {
        val c = client("u-${System.nanoTime()}")
        val url = c.streamUrlAsync("t1")
        validMedia = "m2" // server restarted
        val http = OkHttpClient.Builder().addInterceptor(MediaTokenInterceptor { c }).build()
        fun play() = http.newCall(Request.Builder().url(url).build()).execute().use { it.code }
        assertEquals(200, play())
        assertEquals(listOf<String?>("m1", "m2"), streamed.toList())
        // From then on the good token goes out first, whatever the URL says.
        assertEquals(200, play())
        assertEquals(listOf<String?>("m1", "m2", "m2"), streamed.toList())
        assertEquals(2, mediaTokens.get())
    }

    @Test fun `other servers never see the token`() = runBlocking {
        val c = client("u-${System.nanoTime()}")
        c.ensureMediaToken()
        val other = MockWebServer().apply { enqueue(MockResponse()); start() }
        try {
            val http = OkHttpClient.Builder().addInterceptor(MediaTokenInterceptor { c }).build()
            http.newCall(Request.Builder().url(other.url("/x?mt=theirs")).build()).execute().close()
            assertEquals("theirs", other.takeRequest().requestUrl!!.queryParameter("mt"))
        } finally { other.shutdown() }
    }

    @Test fun `slow connections ask for the small copy`() = runBlocking {
        val p = app.resona.provider.ResonaServerProvider(client("u-${System.nanoTime()}"), app.resona.core.model.ProviderAccountId("a"), "T")
        suspend fun variant(o: app.resona.core.provider.StreamOptions) =
            (p.streamUri(app.resona.core.model.TrackId("t"), o) as app.resona.core.provider.ProviderResult.Success).value.let { java.net.URI(it).query }
                .split('&').firstOrNull { it.startsWith("variant=") }
        assertEquals(null, variant(app.resona.core.provider.StreamOptions(isVideo = false)))
        assertEquals("variant=low", variant(app.resona.core.provider.StreamOptions(isVideo = false, lowBandwidth = true)))
        assertEquals("variant=audio", variant(app.resona.core.provider.StreamOptions(isVideo = true, audioOnly = true)))
        assertEquals("variant=low", variant(app.resona.core.provider.StreamOptions(isVideo = true, audioOnly = true, lowBandwidth = true)))
    }
}
