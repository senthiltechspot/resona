package app.resona.core.provider.jellyfin

import app.resona.core.model.ProviderAccountId
import app.resona.core.model.TrackId
import app.resona.core.provider.ProviderResult
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer

/**
 * Regression: Jellyfin revokes a device's previous token on every sign-in, so separate provider
 * instances for one account must share a session. Otherwise the UI's stream URLs carried a token
 * that the sync engine's later sign-in had already revoked, and playback failed with HTTP 401.
 */
class JellyfinSessionTest {
    private lateinit var server: MockWebServer

    @BeforeTest
    fun setUp() {
        server = MockWebServer().also { it.start() }
    }

    @AfterTest
    fun tearDown() = server.shutdown()

    private fun provider(accountId: String = "acc-shared") = JellyfinMusicProvider(
        config = JellyfinConfig(
            baseUrl = server.url("/").toString(),
            username = "listener",
            password = "hunter2",
            allowCleartext = true, // MockWebServer is plain HTTP
        ),
        accountId = ProviderAccountId(accountId),
        displayName = "Home server",
    )

    private fun enqueueAuth(token: String) = server.enqueue(
        MockResponse().setResponseCode(200).setHeader("Content-Type", "application/json")
            .setBody("""{"AccessToken":"$token","User":{"Id":"user-1"}}"""),
    )

    @Test
    fun instancesForOneAccountShareOneSignIn() = runTest {
        enqueueAuth("token-1")
        val ui = provider()
        val sync = provider()

        val uiUrl = (ui.streamUri(TrackId("song-1")) as ProviderResult.Success).value
        val syncUrl = (sync.streamUri(TrackId("song-2")) as ProviderResult.Success).value

        assertEquals(1, server.requestCount, "the second instance must reuse the session, not sign in again")
        assertTrue("api_key=token-1" in uiUrl)
        assertTrue("api_key=token-1" in syncUrl)
    }

    @Test
    fun concurrentFirstUseSignsInOnce() = runTest {
        enqueueAuth("token-1")
        val ui = provider("acc-race")
        val sync = provider("acc-race")

        val urls = listOf(
            async(Dispatchers.IO) { ui.streamUri(TrackId("a")) },
            async(Dispatchers.IO) { sync.streamUri(TrackId("b")) },
        ).awaitAll().map { (it as ProviderResult.Success).value }

        assertEquals(1, server.requestCount, "racing instances must not each sign in")
        assertTrue(urls.all { "api_key=token-1" in it })
    }

    @Test
    fun streamUrlCarriesCurrentAndLegacyTokenParameters() = runTest {
        enqueueAuth("token-1")
        val url = (provider("acc-params").streamUri(TrackId("song")) as ProviderResult.Success).value
            .toHttpUrl()

        // Jellyfin 10.9+ only accepts "ApiKey" unless legacy authorization is switched on.
        assertEquals("token-1", url.queryParameter("ApiKey"))
        assertEquals("token-1", url.queryParameter("api_key"))
    }

    @Test
    fun differentAccountsKeepSeparateSessions() = runTest {
        enqueueAuth("token-a")
        enqueueAuth("token-b")

        val a = (provider("acc-a").streamUri(TrackId("x")) as ProviderResult.Success).value
        val b = (provider("acc-b").streamUri(TrackId("x")) as ProviderResult.Success).value

        assertEquals(2, server.requestCount)
        assertTrue("api_key=token-a" in a)
        assertTrue("api_key=token-b" in b)
    }
}
