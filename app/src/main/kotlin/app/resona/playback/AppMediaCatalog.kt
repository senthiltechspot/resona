package app.resona.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import app.resona.R
import app.resona.ResonaDependencies
import app.resona.core.data.LibraryTrackRow
import app.resona.core.player.MediaCatalog
import kotlinx.coroutines.flow.first

/** Android Auto reads the synced library, including while the Activity is closed. */
class AppMediaCatalog(private val context: android.content.Context, private val dependencies: ResonaDependencies) : MediaCatalog {
    private fun folder(id: String, title: String) = MediaItem.Builder().setMediaId(id).setMediaMetadata(
        MediaMetadata.Builder().setTitle(title).setIsBrowsable(true).setIsPlayable(false).build()).build()
    private fun folders() = listOf(
        folder("songs", context.getString(R.string.section_tracks)),
        folder("albums", context.getString(R.string.search_albums)),
        folder("liked", context.getString(R.string.smart_liked_songs)),
        folder("downloaded", context.getString(R.string.smart_downloaded)),
    )
    private suspend fun rows(): List<LibraryTrackRow> {
        val account = dependencies.accountManager.current() ?: return emptyList()
        return dependencies.libraryRepository.libraryTracks(account.id).first()
    }
    private fun LibraryTrackRow.browseItem() = MediaItem.Builder().setMediaId(recordingId).setMediaMetadata(
        MediaMetadata.Builder().setTitle(title).setArtist(artistName).setAlbumTitle(albumTitle)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC).setIsBrowsable(false).setIsPlayable(true).build()).build()

    override suspend fun children(parentId: String, page: Int, pageSize: Int): List<MediaItem> {
        if (page < 0 || pageSize < 1) return emptyList()
        val group = parentId.takeIf { it.startsWith("page:") }?.split(':', limit = 3)
        val offset = group?.getOrNull(1)?.toIntOrNull()
        if (group != null && (offset == null || offset < 0 || offset % 200 != 0)) return emptyList()
        val parent = group?.getOrNull(2) ?: parentId
        val all = if (parent == "root") folders() else {
            val rows = rows()
            when {
                parent == "albums" -> rows.filter { it.albumId != null }.distinctBy { it.albumId }
                    .map { folder("album:${it.albumId}", it.albumTitle.orEmpty()) }
                parent == "songs" -> rows.map { it.browseItem() }
                parent == "liked" -> {
                    val ids = dependencies.libraryRepository.starredRecordingIds().first().toSet()
                    rows.filter { it.recordingId in ids }.map { it.browseItem() }
                }
                parent == "downloaded" -> {
                    val ids = dependencies.libraryRepository.offlineRecordingIds().first().toSet()
                    rows.filter { it.recordingId in ids }.map { it.browseItem() }
                }
                parent.startsWith("album:") -> rows.filter { it.albumId == parent.removePrefix("album:") }.map { it.browseItem() }
                else -> emptyList()
            }
        }
        // Auto often requests MAX_VALUE instead of paging. Keep Binder responses bounded with
        // visible range folders, so every item remains reachable in large libraries.
        val visible = if (offset != null) all.drop(offset).take(200) else if (all.size > 200) {
            all.indices.step(200).map { start -> folder("page:$start:$parent", "${start + 1}–${minOf(start + 200, all.size)}") }
        } else all
        val start = (page.toLong() * pageSize).coerceAtMost(visible.size.toLong()).toInt()
        return visible.drop(start).take(pageSize)
    }

    override suspend fun search(query: String): List<MediaItem> = rows().filter { row ->
        listOfNotNull(row.title, row.artistName, row.albumTitle).any { it.contains(query.trim(), ignoreCase = true) }
    }.take(200).map { it.browseItem() }

    override suspend fun item(mediaId: String): MediaItem? {
        if (mediaId == "root") return folder("root", "Resona")
        folders().firstOrNull { it.mediaId == mediaId }?.let { return it }
        val rows = rows()
        if (mediaId.startsWith("page:")) {
            val parts = mediaId.split(':', limit = 3)
            if (parts.size != 3) return null
            return children(parts[2], 0, Int.MAX_VALUE).firstOrNull { it.mediaId == mediaId }
        }
        if (mediaId.startsWith("album:")) return rows.firstOrNull { it.albumId == mediaId.removePrefix("album:") }
            ?.let { folder(mediaId, it.albumTitle.orEmpty()) }
        return rows.firstOrNull { it.recordingId == mediaId }?.browseItem()
    }

    override suspend fun resolve(mediaIds: List<String>): List<MediaItem> {
        val account = dependencies.accountManager.current() ?: return emptyList()
        val provider = dependencies.accountManager.providerFor(account) ?: return emptyList()
        val byId = rows().associateBy { it.recordingId }
        return LibraryPlayback(dependencies.libraryRepository, provider).mediaItemsFor(
            mediaIds.mapNotNull { byId[it] }, allowNetwork = !dependencies.appSettings.offlineMode)
    }
}
