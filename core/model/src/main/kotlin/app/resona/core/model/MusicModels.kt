package app.resona.core.model

@JvmInline value class ProviderId(val value: String)
@JvmInline value class ProviderAccountId(val value: String)
@JvmInline value class RecordingId(val value: String)
@JvmInline value class TrackId(val value: String)
@JvmInline value class AlbumId(val value: String)
@JvmInline value class ArtistId(val value: String)

data class Artist(
    val id: ArtistId,
    val name: String,
    val artworkUrl: String? = null,
)

data class Album(
    val id: AlbumId,
    val title: String,
    val artist: Artist,
    val year: Int? = null,
    val artworkUrl: String? = null,
)

data class Track(
    val id: TrackId,
    val recordingId: RecordingId,
    val providerId: ProviderId,
    val providerAccountId: ProviderAccountId,
    val providerTrackId: String,
    val title: String,
    val artist: Artist,
    val album: Album? = null,
    val durationMs: Long,
    val artworkUrl: String? = album?.artworkUrl,
    /** Opaque provider artwork id. Persisted instead of [artworkUrl], which carries credentials. */
    val artworkId: String? = null,
    val streamUri: String? = null,
    /** When the server first had this track (UTC epoch ms); null when the provider doesn't say. */
    val addedAtEpochMs: Long? = null,
    /** Container-level mime of the source file (e.g. `video/mp4`); null when unknown. */
    val mimeType: String? = null,
)

data class TrackSourceId(
    val accountId: ProviderAccountId,
    val remoteId: String,
)

data class PlaylistEntry(
    val entryId: String,
    val track: Track,
)

data class PlaybackQueue(
    val entries: List<PlaylistEntry> = emptyList(),
    val currentEntryId: String? = null,
) {
    init {
        require(entries.map { it.entryId }.distinct().size == entries.size) {
            "Queue entry IDs must be unique even when tracks repeat"
        }
        require(currentEntryId == null || entries.any { it.entryId == currentEntryId }) {
            "Current entry must exist in the queue"
        }
    }
}
