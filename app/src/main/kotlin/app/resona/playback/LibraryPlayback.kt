package app.resona.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import app.resona.core.data.LibraryRepository
import app.resona.core.data.LibraryTrackRow
import app.resona.core.data.QueueEntryEntity
import app.resona.core.model.Album
import app.resona.core.model.AlbumId
import app.resona.core.model.Artist
import app.resona.core.model.ArtistId
import app.resona.core.model.ProviderAccountId
import app.resona.core.model.RecordingId
import app.resona.core.model.Track
import app.resona.core.model.TrackId
import app.resona.core.provider.ArtworkProvider
import app.resona.core.provider.MusicProvider
import app.resona.core.provider.ProviderResult
import kotlinx.coroutines.flow.first
import java.util.UUID

/** Key under which a media item carries the provider's own track id. */
const val EXTRA_REMOTE_ID = "app.resona.remoteId"

/**
 * The provider track id travels with the media item so screens can talk to the provider about
 * whatever is playing — fetching lyrics, say — without first having to find the track in the synced
 * library. Anything played from a server browse is not necessarily synced yet.
 */
fun providerExtras(remoteId: String): android.os.Bundle =
    android.os.Bundle().apply { putString(EXTRA_REMOTE_ID, remoteId) }

/** The provider track id carried by the currently loaded media item, if any. */
fun androidx.media3.common.MediaMetadata.remoteId(): String? = extras?.getString(EXTRA_REMOTE_ID)

/** Artwork URL rebuilt from the stored id, or null when the provider can't serve artwork. */
fun LibraryTrackRow.artworkUrl(provider: MusicProvider, size: Int? = null): String? {
    val id = coverArtId ?: return null
    return (provider as? ArtworkProvider)?.artworkUri(id, size)
}

/**
 * Presents a synced row as a domain [Track] so offline library data can drive the same screens as a
 * live server response. The stream URI stays null — it is resolved just in time at playback.
 */
fun LibraryTrackRow.toTrack(provider: MusicProvider): Track {
    val artist = Artist(ArtistId(artistId ?: "artist:${artistName.orEmpty()}"), artistName ?: "Unknown artist")
    return Track(
        id = TrackId(remoteId),
        recordingId = RecordingId(recordingId),
        providerId = provider.id,
        providerAccountId = ProviderAccountId(accountId),
        providerTrackId = remoteId,
        title = title,
        artist = artist,
        album = albumId?.let {
            Album(
                id = AlbumId(it),
                title = albumTitle ?: "Unknown album",
                artist = artist,
                year = albumYear,
                artworkUrl = artworkUrl(provider),
            )
        },
        durationMs = durationMs,
        artworkUrl = artworkUrl(provider),
        artworkId = coverArtId,
        streamUri = null,
        mimeType = this.mimeType,
    )
}

/**
 * Turns synced [LibraryTrackRow]s into resolved Media3 items and keeps the persisted queue in step.
 * Stream URLs are resolved through the active provider at build time and never stored.
 */
class LibraryPlayback(
    private val repository: LibraryRepository,
    private val provider: MusicProvider,
) {
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    suspend fun mediaItemsFor(
        rows: List<LibraryTrackRow>,
        allowNetwork: Boolean = true,
    ): List<MediaItem> {
        val downloaded = if (rows.any { StreamChoice.isVideo(it.mimeType) }) {
            repository.offlineRecordingIds().first().toSet()
        } else emptySet()
        return rows.mapNotNull { row -> mediaItem(row, allowNetwork, row.recordingId in downloaded) }
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private suspend fun mediaItem(row: LibraryTrackRow, allowNetwork: Boolean, downloaded: Boolean): MediaItem? {
        val localUri = repository.completedLocalUri(row.recordingId)
        val isVideo = StreamChoice.isVideo(row.mimeType)
        // A downloaded video plays its kept original (found in the cache by the plain key); others
        // may stream lighter: only the sound in Music mode, or the server's 720p copy.
        val uri = localUri ?: if (allowNetwork) {
            val result = if (isVideo && !downloaded) provider.streamUri(TrackId(row.remoteId), StreamChoice.options(row.mimeType))
                else provider.streamUri(TrackId(row.remoteId))
            when (result) {
                is ProviderResult.Success -> result.value
                is ProviderResult.Failure -> return null
            }
        } else null
        return MediaItem.Builder()
            .setMediaId(row.recordingId)
            .setUri(uri)
            .apply {
                // A stable key so cached/preloaded bytes survive the per-request auth-salt rotation
                // in the stream URL, and so an explicit download is found by playback too. Lighter
                // forms of a video get their own key.
                if (localUri == null && uri?.startsWith("http", ignoreCase = true) == true) {
                    setCustomCacheKey(
                        StreamChoice.cacheKey(app.resona.core.player.download.ResonaDownloads.cacheKey(row.accountId, row.remoteId), uri),
                    )
                }
            }
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                    .setTitle(row.title)
                    .setArtist(row.artistName)
                    .setAlbumTitle(row.albumTitle)
                    .setArtworkUri(row.artworkUrl(provider)?.let(android.net.Uri::parse))
                    .setExtras(providerExtras(row.remoteId).apply { if (isVideo && !downloaded) putBoolean(StreamChoice.EXTRA_IS_VIDEO, true) })
                    .build(),
            )
            .build()
    }

    /** Resolve a single row — used for progressive queue loading so playback need not wait on a
     *  stream URL for every track in a long list before the first note plays. */
    suspend fun mediaItemFor(row: LibraryTrackRow, allowNetwork: Boolean = true): MediaItem? =
        mediaItemsFor(listOf(row), allowNetwork).firstOrNull()

    /** The provider used to resolve artwork and streams for these rows. */
    val musicProvider: MusicProvider get() = provider

    suspend fun persistQueue(rows: List<LibraryTrackRow>) {
        repository.saveQueue(
            rows.mapIndexed { index, row ->
                QueueEntryEntity(
                    id = UUID.randomUUID().toString(),
                    recordingId = row.recordingId,
                    preferredAccountId = row.accountId,
                    position = index.toLong(),
                    origin = "library",
                )
            },
        )
    }
}
