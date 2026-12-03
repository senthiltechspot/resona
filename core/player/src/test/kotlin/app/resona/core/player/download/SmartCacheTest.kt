package app.resona.core.player.download

import kotlin.test.Test
import kotlin.test.assertEquals

class SmartCacheTest {
    private val album = SmartCache.Collection(
        id = "album-1",
        kind = SmartCache.CollectionKind.Album,
        name = "Album",
        trackIds = setOf("shared", "album-only"),
        createdAtEpochMs = 1L,
    )

    @Test
    fun `removing a collection preserves tracks retained by another collection`() {
        val playlist = SmartCache.Collection(
            id = "playlist-1",
            kind = SmartCache.CollectionKind.Playlist,
            name = "Playlist",
            trackIds = setOf("shared", "playlist-only"),
            createdAtEpochMs = 2L,
        )

        assertEquals(setOf("album-only"), SmartCache.tracksToRemove(album, listOf(playlist)))
    }

    @Test
    fun `removing the final owner releases every owned track`() {
        assertEquals(setOf("shared", "album-only"), SmartCache.tracksToRemove(album, emptyList()))
    }
}
