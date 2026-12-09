package app.resona.server.sqlite

import app.resona.server.shared.LyricsRecord
import app.resona.server.shared.MetadataRecord
import app.resona.server.shared.ServerSession
import app.resona.server.shared.ServerTrack
import app.resona.server.shared.ServerUser
import app.resona.server.shared.ThumbnailRecord
import app.resona.server.shared.TrackKind
import app.resona.server.shared.albumIdOf
import app.resona.server.shared.artistIdOf
import org.junit.Test
import java.sql.SQLException
import kotlin.io.path.createTempDirectory
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ServerStoreTest {

    private fun newStore(): ServerStore = ServerStore(createTempDirectory("server-store-test").toFile())

    private fun track(suffix: String = "a"): ServerTrack = ServerTrack(
        id = "track:local:/music/$suffix.mp3", path = "/music/$suffix.mp3", kind = TrackKind.LOCAL,
        artistId = artistIdOf("Artist"), artistName = "Artist",
        albumId = albumIdOf("Album", "Artist"), albumTitle = "Album",
        title = "A Song", durationMs = 1234, sizeBytes = 9999,
        mimeType = "audio/mpeg", codec = "mp3", year = 2020, addedAtMs = System.currentTimeMillis(),
    )

    @Test
    fun `everyday track reads skip the cover blob, trackWithCoverArt keeps it`() {
        newStore().use { s ->
            val cover = ByteArray(2_000_000) { 7 }
            val plain = track("art")
            s.replaceAll(listOf(ServerTrack(
                id = plain.id, path = plain.path, kind = plain.kind, artistId = plain.artistId, artistName = plain.artistName,
                albumId = plain.albumId, albumTitle = plain.albumTitle, title = plain.title, durationMs = plain.durationMs,
                mimeType = plain.mimeType, sizeBytes = plain.sizeBytes, codec = plain.codec, year = plain.year,
                addedAtMs = plain.addedAtMs, coverArt = cover, coverArtMime = "image/jpeg",
            )))
            val id = "track:local:/music/art.mp3"
            val light = assertNotNull(s.track(id))
            assertNull(light.coverArt, "streaming must not load the cover blob on every request")
            assertEquals("image/jpeg", light.coverArtMime)
            assertNull(s.tracks().single().coverArt)
            assertEquals(cover.size, assertNotNull(s.trackWithCoverArt(id)).coverArt?.size)
        }
    }

    @Test
    fun `replaceAll inserts tracks, artists, albums including albumTitle and webDavNodeId`() {
        newStore().use { s ->
            val webDav = ServerTrack(
                id = "track:webdav:https://dav/a.mp3",
                path = "https://dav/a.mp3",
                kind = TrackKind.WEBDAV,
                artistId = artistIdOf("Artist"),
                artistName = "Artist",
                albumId = albumIdOf("Album", "Artist"),
                albumTitle = "Album",
                title = "A Song",
                durationMs = 1234,
                sizeBytes = 9999,
                mimeType = "audio/mpeg",
                codec = "mp3",
                year = 2020,
                addedAtMs = System.currentTimeMillis(),
                webDavNodeId = "Artist/Album/a.mp3",
            )
            s.replaceAll(listOf(webDav))
            val t = s.track("track:webdav:https://dav/a.mp3")
            assertNotNull(t)
            assertEquals("Album", t.albumTitle)
            assertEquals("Artist/Album/a.mp3", t.webDavNodeId)
            assertEquals("Artist", s.artist("artist:artist")?.name)
            assertEquals("Album", s.album("album:album|artist")?.title)
            assertTrue(s.artists().isNotEmpty())
        }
    }

    @Test
    fun `search matches artistName and albumTitle and escapes SQL wildcards`() {
        newStore().use { s ->
            val t1 = ServerTrack(
                id = "t1", path = "/a.mp3", kind = TrackKind.LOCAL,
                artistId = "artist:the%band", artistName = "The%Band",
                albumId = "album:live|the%band", albumTitle = "Live_Record",
                title = "Intro", durationMs = 1000, sizeBytes = 100,
                mimeType = "audio/mpeg", codec = "mp3", year = 2024, addedAtMs = 1L,
            )
            val t2 = track("other")
            s.replaceAll(listOf(t1, t2))
            assertEquals(listOf("t1"), s.search("The%Band").map { it.id })
            assertEquals(listOf("t1"), s.search("Live_Record").map { it.id })
            assertEquals(listOf("t1"), s.search("%").map { it.id })
        }
    }

    @Test
    fun `replaceAll replaces the library`() {
        newStore().use { s ->
            s.replaceAll(listOf(track("a"), track("b")))
            assertEquals(2, s.tracks().size)
            s.replaceAll(listOf(track("a")))
            assertEquals(1, s.tracks().size)
        }
    }

    @Test
    fun `search and tracksForAlbum filter`() {
        newStore().use { s ->
            s.replaceAll(listOf(track()))
            assertEquals(1, s.search("song").size)
            assertEquals(1, s.tracksForAlbum("album:album|artist").size)
            assertEquals(0, s.search("zzz").size)
        }
    }

    @Test
    fun `upsertTracks preserves album title and keeps unrelated rows`() {
        newStore().use { s ->
            s.replaceAll(listOf(track("a")))
            s.upsertTracks(listOf(track("b")))
            assertEquals(2, s.tracks().size)
            val b = s.track("track:local:/music/b.mp3")
            assertNotNull(b)
            assertEquals("Album", b.albumTitle)
            assertEquals(2, s.tracksForAlbum("album:album|artist").size)
        }
    }

    @Test
    fun `lyrics round trip`() {
        newStore().use { s ->
            s.setLyrics(LyricsRecord("t1", "[00:01.00]Hello", "Hello"))
            assertEquals("[00:01.00]Hello", s.lyrics("t1")?.synced)
        }
    }

    @Test
    fun `thumbnail round trip`() {
        newStore().use { s ->
            s.setThumbnail(ThumbnailRecord("t1", byteArrayOf(1, 2, 3), "image/png"))
            assertEquals("image/png", s.thumbnail("t1")?.mimeType)
        }
    }

    @Test
    fun `metadata round trip`() {
        newStore().use { s ->
            s.setMetadata(MetadataRecord("t1", "mb-id", "yt-id", "musicbrainz"))
            assertEquals("mb-id", s.metadata("t1")?.musicbrainzRecordingId)
        }
    }

    @Test
    fun `users round trip and duplicate username throws`() {
        newStore().use { s ->
            val u = ServerUser("u1", "bob", ServerUser.ROLE_ADMIN, 1234)
            s.createUser(u, "hash1")
            assertEquals("hash1", s.userWithPasswordHash("u1")?.second)
            assertFailsWith<SQLException> {
                s.createUser(ServerUser("u2", "bob", ServerUser.ROLE_USER), "hash2")
            }
        }
    }

    @Test
    fun `sessions round trip and expired sessions deleted`() {
        newStore().use { s ->
            s.insertSession(ServerSession("tokHash", "u1", System.currentTimeMillis() + 10_000))
            assertNotNull(s.session("tokHash"))
            s.insertSession(ServerSession("oldHash", "u1", System.currentTimeMillis() - 1_000))
            s.deleteExpiredSessions()
            assertNull(s.session("oldHash"))
        }
    }


    @Test
    fun `a 10k-song library loads quickly`() {
        newStore().use { s ->
            val tracks = (1..10_000).map { i ->
                ServerTrack(
                    id = "track:local:/music/$i.mp3", path = "/music/$i.mp3", kind = TrackKind.LOCAL,
                    artistId = artistIdOf("Artist ${i % 400}"), artistName = "Artist ${i % 400}",
                    albumId = albumIdOf("Album ${i % 900}", "Artist ${i % 400}"), albumTitle = "Album ${i % 900}",
                    title = "Song $i", durationMs = 200_000, sizeBytes = 5_000_000,
                    mimeType = "audio/mpeg", codec = "mp3", year = 2020, addedAtMs = i.toLong(),
                )
            }
            s.replaceAll(tracks)
            (1..10_000 step 3).forEach { s.setLyrics(LyricsRecord("track:local:/music/$it.mp3", "[00:01.00]x", "x")) }
            val started = System.nanoTime()
            val all = s.tracks()
            val status = s.libraryStatus()
            val lyrics = s.lyricsStatus()
            val albums = s.albums()
            val tookMs = (System.nanoTime() - started) / 1_000_000
            assertEquals(10_000, all.size)
            assertEquals(10_000, status.size)
            assertEquals(3_334, lyrics.size)
            assertEquals(tracks.mapNotNull { it.albumId }.distinct().size, albums.size)
            assertTrue(tookMs < 3_000, "library queries took ${tookMs}ms")
            println("10k-song library queries: ${tookMs}ms")
        }
    }
}
