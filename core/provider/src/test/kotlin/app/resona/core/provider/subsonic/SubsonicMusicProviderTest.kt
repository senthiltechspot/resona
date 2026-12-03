package app.resona.core.provider.subsonic

import app.resona.core.model.ProviderAccountId
import app.resona.core.model.TrackId
import app.resona.core.provider.PageRequest
import app.resona.core.provider.ProviderConnection
import app.resona.core.provider.ProviderFailure
import app.resona.core.provider.ProviderResult
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer

class SubsonicMusicProviderTest {
    private lateinit var server: MockWebServer
    private lateinit var provider: SubsonicMusicProvider

    @BeforeTest
    fun setUp() {
        server = MockWebServer().also { it.start() }
        val credentials = SubsonicCredentials(
            baseUrl = server.url("/music").toString(),
            username = "listener",
            password = "hunter2",
            allowCleartext = true, // MockWebServer is plain HTTP; SEC-2 gate is covered by its own test
        )
        provider = SubsonicMusicProvider(
            credentials = credentials,
            accountId = ProviderAccountId("acc-1"),
            displayName = "Home server",
            client = SubsonicClient(credentials),
        )
    }

    @AfterTest
    fun tearDown() = server.shutdown()

    private fun enqueue(body: String) = server.enqueue(
        MockResponse().setResponseCode(200).setHeader("Content-Type", "application/json").setBody(body),
    )

    @Test
    fun `connect negotiates opensubsonic lyrics capability`() = runTest {
        enqueue("""{"subsonic-response":{"status":"ok","version":"1.16.1","type":"navidrome","openSubsonic":true}}""")
        val result = provider.connect()
        assertTrue(result is ProviderResult.Success)
        assertEquals(ProviderConnection.Connected, provider.connection.value)
        assertEquals(app.resona.core.provider.Capability.Supported, provider.capabilities.lyrics)

        val request = server.takeRequest()
        assertTrue(request.path!!.contains("/music/rest/ping"))
        assertTrue(request.path!!.contains("t=") && request.path!!.contains("s="))
        assertTrue(!request.path!!.contains("hunter2"), "raw password must never be sent")
    }

    @Test
    fun `wrong password maps to authentication required`() = runTest {
        enqueue("""{"subsonic-response":{"status":"failed","version":"1.16.1","error":{"code":40,"message":"Wrong username or password"}}}""")
        val result = provider.connect()
        assertTrue(result is ProviderResult.Failure)
        assertEquals(ProviderFailure.AuthenticationRequired, result.reason)
        assertEquals(ProviderConnection.AuthenticationRequired, provider.connection.value)
    }

    @Test
    fun `albums paginate with opaque offset cursor`() = runTest {
        val page = buildString {
            append("""{"subsonic-response":{"status":"ok","version":"1.16.1","albumList2":{"album":[""")
            append((0 until 2).joinToString(",") {
                """{"id":"al$it","name":"Album $it","artist":"A","artistId":"ar1","year":2020,"coverArt":"c$it"}"""
            })
            append("]}}}")
        }
        enqueue(page)
        val first = provider.albums(PageRequest(size = 2))
        assertTrue(first is ProviderResult.Success)
        assertEquals(2, first.value.items.size)
        assertEquals("2", first.value.nextCursor?.value)
        assertTrue(first.value.items[0].artworkUrl!!.contains("/rest/getCoverArt?"))

        enqueue("""{"subsonic-response":{"status":"ok","version":"1.16.1","albumList2":{"album":[]}}}""")
        val second = provider.albums(PageRequest(cursor = first.value.nextCursor, size = 2))
        assertTrue(second is ProviderResult.Success)
        assertNull(second.value.nextCursor)
    }

    @Test
    fun `album tracks derive recording identity from musicbrainz id`() = runTest {
        enqueue(
            """{"subsonic-response":{"status":"ok","version":"1.16.1","album":{"id":"al1","name":"Album","artist":"A","song":[
            {"id":"s1","title":"One","duration":180,"track":1,"musicBrainzId":"mb-1"},
            {"id":"s2","title":"Two","duration":200,"track":2}
            ]}}}""",
        )
        val result = provider.tracks(albumId = "al1")
        assertTrue(result is ProviderResult.Success)
        assertEquals("mbid:mb-1", result.value.items[0].recordingId.value)
        assertEquals("src:acc-1:s2", result.value.items[1].recordingId.value)
        assertEquals(180_000L, result.value.items[0].durationMs)
    }

    @Test
    fun `stream uri is built locally without a network call`() = runTest {
        val result = provider.streamUri(TrackId("s1"))
        assertTrue(result is ProviderResult.Success)
        assertTrue(result.value.contains("/rest/stream"))
        assertTrue(result.value.contains("id=s1"))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `library paging fetches songs in bulk instead of one request per album`() = runTest {
        enqueue(
            """{"subsonic-response":{"status":"ok","version":"1.16.1","searchResult3":{"song":[
            {"id":"s1","title":"One","duration":100},
            {"id":"s2","title":"Two","duration":200}
            ]}}}""",
        )
        val result = provider.tracks(page = PageRequest(size = 2))

        assertTrue(result is ProviderResult.Success)
        assertEquals(listOf("One", "Two"), result.value.items.map { it.title })
        // One request for the whole page — the old album walk cost one per album.
        assertEquals(1, server.requestCount)
        assertTrue(server.takeRequest().path!!.contains("/rest/search3"))
        assertEquals("2", result.value.nextCursor?.value)
    }

    @Test
    fun `library paging falls back to the album walk when bulk search is unsupported`() = runTest {
        enqueue("""{"subsonic-response":{"status":"ok","version":"1.16.1","searchResult3":{"song":[]}}}""")
        enqueue("""{"subsonic-response":{"status":"ok","version":"1.16.1","albumList2":{"album":[{"id":"al1","name":"A"}]}}}""")
        enqueue(
            """{"subsonic-response":{"status":"ok","version":"1.16.1","album":{"id":"al1","name":"A","song":[
            {"id":"s9","title":"Deep cut","duration":150}
            ]}}}""",
        )
        val result = provider.tracks(page = PageRequest(size = 50))

        assertTrue(result is ProviderResult.Success)
        assertEquals(listOf("Deep cut"), result.value.items.map { it.title })
    }

    @Test
    fun `lyrics fall back to the name-matched endpoint when the song id has none`() = runTest {
        enqueue("""{"subsonic-response":{"status":"ok","version":"1.16.1","lyricsList":{"structuredLyrics":[]}}}""")
        enqueue(
            """{"subsonic-response":{"status":"ok","version":"1.16.1","lyrics":{"value":"first line\nsecond line\n"}}}""",
        )
        val result = provider.lyrics(TrackId("s1"), artist = "Anirudh", title = "Idhazhin Oram")

        assertTrue(result is ProviderResult.Success)
        assertEquals(listOf("first line", "second line"), result.value.map { it.text })
        assertTrue(result.value.none { it.isSynced })
    }

    @Test
    fun `timestamps make lyrics synced even when the server omits the synced flag`() = runTest {
        // Navidrome 0.63 returns line starts but no "synced" field; trusting the flag alone would
        // render these as plain text and drop the timings.
        enqueue(
            """{"subsonic-response":{"status":"ok","version":"1.16.1","lyricsList":{"structuredLyrics":[
            {"displayTitle":"Aravindh","lang":"xxx","line":[
              {"start":17790,"value":"first"},{"start":21610,"value":"second"}
            ]}
            ]}}}""",
        )
        val result = provider.lyrics(TrackId("s1"), artist = "A", title = "T")

        assertTrue(result is ProviderResult.Success)
        assertTrue(result.value.all { it.isSynced })
        assertEquals(listOf(17790L, 21610L), result.value.map { it.startMs })
    }

    @Test
    fun `synced lyrics from the song id are preferred over the fallback`() = runTest {
        enqueue(
            """{"subsonic-response":{"status":"ok","version":"1.16.1","lyricsList":{"structuredLyrics":[
            {"synced":true,"line":[{"start":1000,"value":"timed"}]}
            ]}}}""",
        )
        val result = provider.lyrics(TrackId("s1"), artist = "A", title = "T")

        assertTrue(result is ProviderResult.Success)
        assertEquals(listOf("timed"), result.value.map { it.text })
        assertTrue(result.value.single().isSynced)
        assertEquals(1, server.requestCount) // no needless second lookup
    }

    @Test
    fun `cleartext http is refused without a per-account opt-in`() = runTest {
        val guarded = SubsonicCredentials(
            baseUrl = server.url("/music").toString(),
            username = "listener",
            password = "hunter2",
            // allowCleartext defaults to false
        )
        val strict = SubsonicMusicProvider(
            credentials = guarded,
            accountId = ProviderAccountId("acc-1"),
            displayName = "Home server",
            client = SubsonicClient(guarded),
        )
        val result = strict.connect()
        assertTrue(result is ProviderResult.Failure)
        assertTrue((result.reason as ProviderFailure.Remote).message.contains("Cleartext"))
        assertEquals(0, server.requestCount) // nothing left the device
    }

    @Test
    fun `a redirect to another host does not carry credentials`() = runTest {
        val other = MockWebServer().also { it.start() }
        try {
            other.enqueue(
                MockResponse().setResponseCode(200).setHeader("Content-Type", "application/json")
                    .setBody("""{"subsonic-response":{"status":"ok","version":"1.16.1"}}"""),
            )
            server.enqueue(
                MockResponse().setResponseCode(302)
                    .setHeader("Location", other.url("/rest/ping").toString()),
            )

            provider.connect()

            val forwarded = other.takeRequest()
            val path = forwarded.path!!
            assertTrue(!path.contains("t="), "token must not cross hosts")
            assertTrue(!path.contains("s="), "salt must not cross hosts")
            assertTrue(!path.contains("u="), "username must not cross hosts")
        } finally {
            other.shutdown()
        }
    }

    @Test
    fun `rate limiting surfaces retry after`() = runTest {
        server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "12"))
        val result = provider.albums(PageRequest())
        assertTrue(result is ProviderResult.Failure)
        assertEquals(ProviderFailure.RateLimited(12_000), result.reason)
    }

    @Test
    fun `artist albums map from getArtist`() = runTest {
        enqueue(
            """{"subsonic-response":{"status":"ok","version":"1.16.1","artist":{"id":"ar1","name":"A","album":[
            {"id":"al1","name":"First","year":2019},
            {"id":"al2","name":"Second","year":2021}
            ]}}}""",
        )
        val result = provider.artistAlbums("ar1")
        assertTrue(result is ProviderResult.Success)
        assertEquals(listOf("First", "Second"), result.value.items.map { it.title })
    }

    @Test
    fun `playlist listing preserves artwork counts and missing metadata`() = runTest {
        enqueue("""{"subsonic-response":{"status":"ok","version":"1.16.1","playlists":{"playlist":[
            {"id":"p1","name":"Mix","songCount":1,"coverArt":"pl-cover","changed":"revision-1"},
            {"id":"p2","name":"Empty","songCount":0},
            {"id":"p3","name":"Legacy"}
        ]}}}""")
        val result = provider.playlists()
        assertTrue(result is ProviderResult.Success)
        val playlists = result.value.items
        assertEquals(listOf("p1", "p2", "p3"), playlists.map { it.remoteId })
        assertEquals(1, playlists[0].trackCount)
        assertEquals("pl-cover", playlists[0].coverArtId)
        assertEquals("revision-1", playlists[0].revision)
        assertEquals(0, playlists[1].trackCount)
        assertNull(playlists[1].coverArtId)
        assertNull(playlists[2].trackCount)
        assertNull(playlists[2].coverArtId)
    }

    @Test
    fun `playlist tracks map entries in order`() = runTest {
        enqueue(
            """{"subsonic-response":{"status":"ok","version":"1.16.1","playlist":{"id":"p1","name":"Mix","entry":[
            {"id":"s1","title":"First","duration":100},
            {"id":"s2","title":"Second","duration":200}
            ]}}}""",
        )
        val result = provider.playlistTracks("p1")
        assertTrue(result is ProviderResult.Success)
        assertEquals(listOf("First", "Second"), result.value.items.map { it.title })
    }

    @Test
    fun `playlist replacement rejects a stale revision`() = runTest {
        enqueue("""{"subsonic-response":{"status":"ok","version":"1.16.1","playlist":{"id":"p1","name":"Mix","changed":"2026-02-01"}}}""")
        val result = provider.replacePlaylistEntries("p1", expectedRevision = "2026-01-01", remoteTrackIds = listOf("s1"))
        assertTrue(result is ProviderResult.Failure)
        assertEquals(409, (result.reason as ProviderFailure.Remote).code)
    }
}
