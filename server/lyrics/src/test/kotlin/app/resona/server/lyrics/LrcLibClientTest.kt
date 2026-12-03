package app.resona.server.lyrics

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LrcLibClientTest {

    private lateinit var server: MockWebServer
    private lateinit var client: LrcLibClient

    @BeforeTest
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = LrcLibClient(baseUrl = server.url("/").toString().trimEnd('/'))
    }

    @AfterTest
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun cleansYouTubeTitleBeforeSearching() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """[{"id":1,"trackName":"Song","artistName":"Artist","albumName":"Album",""" +
                    """"duration":180.0,"syncedLyrics":"[00:01.00] hi","lyrics":null,"instrumental":false}]""",
            ),
        )
        val best = client.findBest("Song (Official Music Video) | Label", "Artist - Topic", 180_000)
        assertEquals("[00:01.00] hi", best?.synced)
        val path = server.takeRequest().path.orEmpty()
        assertTrue(path.startsWith("/api/search?"), path)
        assertTrue(path.contains("track_name=Song"), path)
        assertTrue(path.contains("artist_name=Artist"), path)
    }

    @Test
    fun ranksCloseDurationFirstAndPrefersSyncedOnTies() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """[
                  {"id":1,"trackName":"Song","artistName":"Artist","duration":300.0,"syncedLyrics":"[00:10.00] far","lyrics":null},
                  {"id":2,"trackName":"Song","artistName":"Artist","duration":181.0,"syncedLyrics":null,"lyrics":"close plain"},
                  {"id":3,"trackName":"Song","artistName":"Artist","duration":180.0,"syncedLyrics":null,"lyrics":"same plain"},
                  {"id":4,"trackName":"Song","artistName":"Artist","duration":180.0,"syncedLyrics":"[00:05.00] synced","lyrics":null}
                ]""",
            ),
        )
        val candidates = client.candidates("Song", "Artist", 180_000)
        assertEquals(4, candidates.size)
        assertEquals(4, candidates.first().id)
        assertEquals(3, candidates[1].id)
    }

    @Test
    fun fallsBackToPlainLyrics() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """[{"id":7,"trackName":"Song","artistName":"Artist","duration":200.0,""" +
                    """"syncedLyrics":null,"lyrics":"only plain"}]""",
            ),
        )
        val found = client.findBest("Song", "Artist", 200_000)
        assertEquals("", found?.synced)
        assertEquals("only plain", found?.plain)
    }

    @Test
    fun returnsNullWhenNothingMatches() = runTest {
        server.enqueue(MockResponse().setBody("[]"))
        server.enqueue(MockResponse().setBody("[]"))
        server.enqueue(MockResponse().setBody("[]"))
        assertNull(client.findBest("Unknown Song", "Nobody", null))
    }

    @Test
    fun fetchesCandidateById() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"id":42,"trackName":"Song","artistName":"Artist","albumName":"Album",""" +
                    """"duration":201.0,"syncedLyrics":"[00:01.00] line","lyrics":null}""",
            ),
        )
        val candidate = client.byId(42)
        assertEquals(42L, candidate?.id)
        assertEquals("[00:01.00] line", candidate?.synced)
        assertEquals("/api/get/42", server.takeRequest().path)
    }

    @Test
    fun ignoresEntriesWithoutLyrics() = runTest {
        val body =
            """[{"id":1,"trackName":"Song","artistName":"Artist","duration":180.0,""" +
                """"syncedLyrics":null,"lyrics":null,"instrumental":true}]"""
        repeat(3) { server.enqueue(MockResponse().setBody(body)) }
        assertEquals(emptyList(), client.candidates("Song", "Artist", 180_000))
    }
}
