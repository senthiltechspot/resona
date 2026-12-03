package app.resona.browse

import app.resona.core.model.Album
import app.resona.core.model.Track
import app.resona.core.provider.MusicProvider
import app.resona.core.provider.PageCursor
import app.resona.core.provider.PageRequest
import app.resona.core.provider.ProviderFailure
import app.resona.core.provider.ProviderResult

/** Fetch every album page in order; a broken cursor must not spin forever. Cancellation propagates. */
suspend fun loadAlbumSongs(provider: MusicProvider, albums: List<Album>): ProviderResult<List<Track>> {
    val tracks = mutableListOf<Track>()
    for (album in albums.distinctBy { it.id }) {
        var cursor: PageCursor? = null
        val visited = mutableSetOf<PageCursor>()
        do {
            when (val result = provider.tracks(album.id.value, PageRequest(cursor, 200))) {
                is ProviderResult.Failure -> return result
                is ProviderResult.Success -> {
                    tracks += result.value.items
                    cursor = result.value.nextCursor
                    if (cursor != null && !visited.add(cursor)) {
                        return ProviderResult.Failure(ProviderFailure.MalformedData("nextCursor"))
                    }
                }
            }
        } while (cursor != null)
    }
    return ProviderResult.Success(tracks.distinctBy { it.providerAccountId to it.providerTrackId })
}
