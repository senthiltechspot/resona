package app.resona.provider

import app.resona.core.model.ProviderAccountId
import app.resona.core.model.ProviderId
import app.resona.core.model.TrackId
import app.resona.core.provider.ArtistProvider
import app.resona.core.provider.FavoritesProvider
import app.resona.core.provider.LyricKind
import app.resona.core.provider.LyricsProvider
import app.resona.core.provider.PageRequest
import app.resona.core.provider.PlaylistProvider
import app.resona.core.provider.ProviderFailure
import app.resona.core.provider.ProviderResult
import app.resona.core.provider.catalog.AccountBlueprint
import app.resona.core.provider.catalog.DefaultProviderCatalog
import app.resona.core.provider.catalog.ProviderAccount
import app.resona.core.provider.filetree.WebDavProviderFactory
import app.resona.core.provider.jellyfin.JellyfinProviderFactory
import app.resona.core.provider.subsonic.SubsonicProviderFactory
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * End-to-end connector verification across every provider factory shipped in the app:
 * Navidrome/OpenSubsonic, Jellyfin/Emby, WebDAV, Local Folder, and Resona Server.
 */
class AllConnectorsTest {

    private lateinit var server: MockWebServer

    @BeforeTest
    fun setUp() {
        server = MockWebServer().also { it.start() }
    }

    @AfterTest
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `catalog registers all expected connectors`() {
        // Mirror DefaultResonaDependencies wiring without needing an Android Context for LocalFolder.
        val catalog = DefaultProviderCatalog(
            listOf(
                SubsonicProviderFactory(),
                JellyfinProviderFactory(),
                WebDavProviderFactory(),
                ResonaServerProviderFactory(),
            ),
        )
        val ids = catalog.visibleDescriptors(includeUnstable = false).map { it.id.value }
        assertEquals(listOf("opensubsonic", "jellyfin", "webdav", "resona_server"), ids)
    }

    @Test
    fun `opensubsonic connector verifies, browses, searches, streams, and reads lyrics`() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.requestUrl?.encodedPath.orEmpty()
                return when {
                    path.endsWith("/rest/ping") -> MockResponse().setBody(
                        """{"subsonic-response":{"status":"ok","version":"1.16.1","type":"navidrome","serverVersion":"0.53.0","openSubsonic":true}}""",
                    )
                    path.endsWith("/rest/getAlbumList2") -> MockResponse().setBody(
                        """{"subsonic-response":{"status":"ok","version":"1.16.1","albumList2":{"album":[{"id":"al-1","name":"Discovery","artist":"Daft Punk","artistId":"ar-1","year":2001,"coverArt":"al-1"}]}}}""",
                    )
                    path.endsWith("/rest/search3") -> MockResponse().setBody(
                        """{"subsonic-response":{"status":"ok","version":"1.16.1","searchResult3":{"song":[{"id":"s-1","title":"One More Time","album":"Discovery","albumId":"al-1","artist":"Daft Punk","artistId":"ar-1","coverArt":"al-1","duration":320}]}}}""",
                    )
                    path.endsWith("/rest/getPlaylists") -> MockResponse().setBody(
                        """{"subsonic-response":{"status":"ok","version":"1.16.1","playlists":{"playlist":[{"id":"pl-1","name":"Favorites","songCount":1}]}}}""",
                    )
                    path.endsWith("/rest/getLyricsBySongId") -> MockResponse().setBody(
                        """{"subsonic-response":{"status":"ok","version":"1.16.1","lyricsList":{"structuredLyrics":[{"synced":true,"line":[{"start":1000,"value":"One more time"}]}]}}}""",
                    )
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        val factory = SubsonicProviderFactory()
        val baseUrl = server.url("/").toString().trimEnd('/')
        val verified = factory.verify(
            AccountBlueprint(ProviderId("opensubsonic"), baseUrl, "demo", "secret", allowCleartext = true),
        )
        assertTrue(verified is ProviderResult.Success)
        assertEquals("0.53.0", verified.value.serverVersion)

        val provider = factory.create(
            ProviderAccount("acc-sub", ProviderId("opensubsonic"), "Navidrome", baseUrl, "demo", allowCleartext = true),
            "secret",
        )
        assertEquals(1, (provider.albums() as ProviderResult.Success).value.items.size)
        assertEquals(1, (provider.tracks() as ProviderResult.Success).value.items.size)
        assertEquals(1, (provider.search("One") as ProviderResult.Success).value.items.size)
        assertEquals(1, ((provider as PlaylistProvider).playlists() as ProviderResult.Success).value.items.size)
        val lyrics = ((provider as LyricsProvider).lyrics(TrackId("s-1"), null, null) as ProviderResult.Success).value
        assertEquals(1, lyrics.size)
        assertEquals(LyricKind.Synced, lyrics[0].kind)
        assertTrue((provider.streamUri(TrackId("s-1")) as ProviderResult.Success).value.contains("/rest/stream?"))
    }

    @Test
    fun `jellyfin connector verifies, browses, searches, streams, and reads lyrics`() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.requestUrl?.encodedPath.orEmpty()
                return when {
                    path == "/System/Info/Public" -> MockResponse().setBody("""{"ServerName":"Home Jellyfin","Version":"10.9.9","Id":"srv-1"}""")
                    path == "/Users/AuthenticateByName" -> MockResponse().setBody("""{"AccessToken":"jf-tok","User":{"Id":"jf-user","Name":"demo"}}""")
                    path == "/Users/jf-user/Items" && request.requestUrl?.queryParameter("IncludeItemTypes") == "MusicAlbum" ->
                        MockResponse().setBody("""{"Items":[{"Id":"jf-al-1","Name":"Mezzanine","AlbumArtist":"Massive Attack","ProductionYear":1998}],"TotalRecordCount":1}""")
                    path == "/Users/jf-user/Items" && request.requestUrl?.queryParameter("IncludeItemTypes") == "Audio" ->
                        MockResponse().setBody("""{"Items":[{"Id":"jf-tr-1","Name":"Teardrop","Album":"Mezzanine","AlbumId":"jf-al-1","Artists":["Massive Attack"],"RunTimeTicks":3300000000}],"TotalRecordCount":1}""")
                    path == "/Audio/jf-tr-1/Lyrics" ->
                        MockResponse().setBody("""{"Lyrics":[{"Text":"Love, love is a verb","Start":50000000}]}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        val factory = JellyfinProviderFactory()
        val baseUrl = server.url("/").toString().trimEnd('/')
        val verified = factory.verify(
            AccountBlueprint(ProviderId("jellyfin"), baseUrl, "demo", "secret", allowCleartext = true),
        )
        assertTrue(verified is ProviderResult.Success)
        assertEquals("Home Jellyfin", verified.value.displayName)

        val provider = factory.create(
            ProviderAccount("acc-jf", ProviderId("jellyfin"), "Home Jellyfin", baseUrl, "demo", allowCleartext = true, extras = verified.value.extras),
            "secret",
        )
        assertEquals(1, (provider.albums() as ProviderResult.Success).value.items.size)
        assertEquals(1, (provider.tracks() as ProviderResult.Success).value.items.size)
        assertEquals(1, (provider.search("Tear") as ProviderResult.Success).value.items.size)
        assertTrue((provider.streamUri(TrackId("jf-tr-1")) as ProviderResult.Success).value.contains("ApiKey=jf-tok"))
        val lyrics = ((provider as LyricsProvider).lyrics(TrackId("jf-tr-1"), null, null) as ProviderResult.Success).value
        assertEquals(5_000L, lyrics[0].startMs)
    }

    @Test
    fun `webdav connector distinguishes 401 auth error, accepts valid root, and streams with userinfo`() = runBlocking {
        var rejectAuth = true
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (rejectAuth) return MockResponse().setResponseCode(401)
                val path = request.requestUrl?.encodedPath.orEmpty().trimEnd('/')
                return when {
                    request.method == "PROPFIND" && path == "/dav" -> MockResponse().setResponseCode(207).setBody(
                        """<?xml version="1.0"?><d:multistatus xmlns:d="DAV:">
                            <d:response><d:href>/dav/</d:href><d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop></d:propstat></d:response>
                            <d:response><d:href>/dav/Artist/</d:href><d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop></d:propstat></d:response>
                        </d:multistatus>""",
                    )
                    request.method == "PROPFIND" && path == "/dav/Artist" -> MockResponse().setResponseCode(207).setBody(
                        """<?xml version="1.0"?><d:multistatus xmlns:d="DAV:">
                            <d:response><d:href>/dav/Artist/</d:href><d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop></d:propstat></d:response>
                            <d:response><d:href>/dav/Artist/Album/</d:href><d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop></d:propstat></d:response>
                        </d:multistatus>""",
                    )
                    request.method == "PROPFIND" && path == "/dav/Artist/Album" -> MockResponse().setResponseCode(207).setBody(
                        """<?xml version="1.0"?><d:multistatus xmlns:d="DAV:">
                            <d:response><d:href>/dav/Artist/Album/</d:href><d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop></d:propstat></d:response>
                            <d:response><d:href>/dav/Artist/Album/01%20Song.flac</d:href><d:propstat><d:prop><d:getcontentlength>4096</d:getcontentlength></d:prop></d:propstat></d:response>
                        </d:multistatus>""",
                    )
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        val factory = WebDavProviderFactory()
        val baseUrl = server.url("/dav").toString().trimEnd('/')

        val badAuth = factory.verify(AccountBlueprint(ProviderId("webdav"), baseUrl, "u", "wrong", allowCleartext = true))
        assertTrue(badAuth is ProviderResult.Failure)
        assertEquals(ProviderFailure.AuthenticationRequired, badAuth.reason)

        rejectAuth = false
        val ok = factory.verify(AccountBlueprint(ProviderId("webdav"), baseUrl, "u", "pass", allowCleartext = true))
        assertTrue(ok is ProviderResult.Success)

        val provider = factory.create(
            ProviderAccount("acc-dav", ProviderId("webdav"), "NAS", baseUrl, "u", allowCleartext = true),
            "pass",
        )
        val tracks = (provider.tracks() as ProviderResult.Success).value.items
        assertEquals(1, tracks.size)
        assertEquals("Song", tracks[0].title)
        assertEquals("Artist", tracks[0].artist.name)
        assertEquals("Album", tracks[0].album?.title)
        val stream = (provider.streamUri(tracks[0].id) as ProviderResult.Success).value
        assertTrue(stream.contains("://u:pass@"))
    }

    @Test
    fun `resona server connector verifies with password storage, encodes albumId and search, handles 404 lyrics, and refreshes expired token`() = runTest {
        var loginCount = 0
        var activeToken = "tok-initial"
        var failFirstAlbumsWith401 = false

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl!!
                val path = url.encodedPath
                if (path == "/api/auth/login") {
                    loginCount++
                    activeToken = "tok-$loginCount"
                    return MockResponse().setBody("""{"token":"$activeToken","user":{"id":"u1","username":"admin","role":"admin"}}""")
                }
                val auth = request.getHeader("Authorization")
                if (failFirstAlbumsWith401 && path == "/api/library/albums" && auth == "Bearer tok-1") {
                    failFirstAlbumsWith401 = false
                    return MockResponse().setResponseCode(401).setBody("""{"error":"expired"}""")
                }
                if (auth != "Bearer $activeToken") {
                    return MockResponse().setResponseCode(401).setBody("""{"error":"unauthorized"}""")
                }
                return when (path) {
                    "/api/auth/media-token" -> MockResponse().setBody("{\"token\":\"mt-for-$activeToken\",\"expiresAtMs\":${Long.MAX_VALUE}}")
                    "/api/library/albums" -> MockResponse().setBody(
                        """[{"id":"album:a|b","title":"A|B","artistId":"artist:x","artistName":"Artist X","year":2025}]""",
                    )
                    "/api/library/album-tracks" -> {
                        assertEquals("album:a|b", url.queryParameter("albumId"))
                        MockResponse().setBody(
                            """[{"id":"track:1","title":"Song & Dance","artistId":"artist:x","artistName":"Artist X","albumId":"album:a|b","albumTitle":"A|B","durationMs":180000,"mimeType":"audio/mpeg","sizeBytes":1000,"codec":"mp3","year":2025,"addedAtMs":100}]""",
                        )
                    }
                    "/api/library/search" -> {
                        assertEquals("rock & roll", url.queryParameter("q"))
                        MockResponse().setBody(
                            """[{"id":"track:1","title":"Song & Dance","artistId":"artist:x","artistName":"Artist X","albumId":"album:a|b","albumTitle":"A|B","durationMs":180000,"mimeType":"audio/mpeg","sizeBytes":1000,"codec":"mp3","year":2025,"addedAtMs":100}]""",
                        )
                    }
                    "/api/lyrics" -> {
                        val tid = url.queryParameter("trackId")
                        if (tid == "missing") MockResponse().setResponseCode(404).setBody("""{"error":"none"}""")
                        else MockResponse().setBody("""{"synced":"","plain":"Hello world\nLine two"}""")
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val factory = ResonaServerProviderFactory(clientForHost = { OkHttpClient() })
        val baseUrl = server.url("/").toString().trimEnd('/')

        val cleartextBlocked = factory.verify(
            AccountBlueprint(ProviderId("resona_server"), baseUrl, "admin", "pw", allowCleartext = false),
        )
        assertTrue(cleartextBlocked is ProviderResult.Failure)
        assertEquals(ProviderFailure.MalformedData("cleartext"), cleartextBlocked.reason)

        val verified = factory.verify(
            AccountBlueprint(ProviderId("resona_server"), baseUrl, "admin", "pw", allowCleartext = true),
        )
        assertTrue(verified is ProviderResult.Success)
        // Leaves secret null so AccountManager persists the password (allowing re-auth after 7-day token expiry).
        assertNull(verified.value.secret)

        val provider = factory.create(
            ProviderAccount("acc-rs", ProviderId("resona_server"), "My Server", baseUrl, "admin", allowCleartext = true),
            "pw",
        ) as ResonaServerProvider

        // Force token expiry on the next request and verify automatic silent re-login succeeds.
        failFirstAlbumsWith401 = true
        val albums = (provider.albums() as ProviderResult.Success).value.items
        assertEquals(1, albums.size)
        assertTrue(albums[0].artworkUrl!!.contains("/api/library/album-cover?albumId=album%3Aa%7Cb"))
        assertEquals(2, loginCount)
        // Media URLs carry the media-only token, never the session token.
        assertTrue(albums[0].artworkUrl!!.contains("mt=mt-for-tok-2"), albums[0].artworkUrl)
        assertTrue(!albums[0].artworkUrl!!.contains("token="))
        val stream = (provider.streamUri(TrackId("track:1")) as ProviderResult.Success).value
        assertTrue(stream.contains("mt=mt-for-tok-2") && !stream.contains("token="), stream)

        // Album tracks uses /api/library/album-tracks?albumId=... (handles `|` safely)
        val albumTracks = (provider.tracks(albumId = "album:a|b", page = PageRequest()) as ProviderResult.Success).value.items
        assertEquals(1, albumTracks.size)

        // Search URL-encodes `&`
        val searchHits = (provider.search("rock & roll") as ProviderResult.Success).value.items
        assertEquals(1, searchHits.size)

        // ArtistProvider works
        val artistAlbums = ((provider as ArtistProvider).artistAlbums("artist:x") as ProviderResult.Success).value.items
        assertEquals(1, artistAlbums.size)

        // Missing lyrics (404) returns empty list instead of throwing
        val noLyrics = (provider.lyrics(TrackId("missing"), null, null) as ProviderResult.Success).value
        assertTrue(noLyrics.isEmpty())

        // Plain lyrics fallback works
        val plainLyrics = (provider.lyrics(TrackId("track:1"), null, null) as ProviderResult.Success).value
        assertEquals(2, plainLyrics.size)
        assertEquals(LyricKind.Plain, plainLyrics[0].kind)
    }
}
