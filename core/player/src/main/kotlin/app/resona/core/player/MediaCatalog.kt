package app.resona.core.player

import androidx.media3.common.MediaItem

/** App-owned catalog; the playback module never depends on Room or a provider adapter. */
interface MediaCatalog {
    suspend fun children(parentId: String, page: Int, pageSize: Int): List<MediaItem>
    suspend fun search(query: String): List<MediaItem>
    suspend fun item(mediaId: String): MediaItem?
    suspend fun resolve(mediaIds: List<String>): List<MediaItem>
}

interface MediaCatalogOwner {
    val mediaCatalog: MediaCatalog
}
