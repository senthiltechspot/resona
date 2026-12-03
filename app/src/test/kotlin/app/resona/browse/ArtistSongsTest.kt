package app.resona.browse

import app.resona.FakeMusicProvider
import app.resona.core.model.Album
import app.resona.core.model.AlbumId
import app.resona.core.model.Artist
import app.resona.core.model.ArtistId
import app.resona.core.model.Track
import app.resona.core.provider.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class ArtistSongsTest {
    private val album = Album(AlbumId("album"), "Album", Artist(ArtistId("artist"), "Artist"))
    @Test fun `cursor loop stops instead of hanging artist songs`() = runTest {
        var calls = 0
        val provider = object : MusicProvider by FakeMusicProvider() {
            override suspend fun tracks(albumId: String?, page: PageRequest): ProviderResult<ProviderPage<Track>> {
                calls++
                return ProviderResult.Success(ProviderPage(emptyList(), PageCursor("same"), "id"))
            }
        }
        assertTrue(loadAlbumSongs(provider, listOf(album)) is ProviderResult.Failure)
        assertEquals(2, calls)
    }
    @Test fun `all album pages fetched and duplicate albums skipped`() = runTest {
        val cursors = mutableListOf<PageCursor?>()
        val provider = object : MusicProvider by FakeMusicProvider() {
            override suspend fun tracks(albumId: String?, page: PageRequest): ProviderResult<ProviderPage<Track>> {
                cursors += page.cursor
                return ProviderResult.Success(ProviderPage(emptyList(), if (page.cursor == null) PageCursor("next") else null, "id"))
            }
        }
        assertTrue(loadAlbumSongs(provider, listOf(album, album)) is ProviderResult.Success)
        assertEquals(listOf(null, PageCursor("next")), cursors)
    }
}
