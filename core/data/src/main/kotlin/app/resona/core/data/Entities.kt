package app.resona.core.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

@Entity(tableName = "provider_accounts")
data class ProviderAccountEntity(
    @androidx.room.PrimaryKey val id: String,
    val providerId: String,
    val displayName: String,
    val credentialHandle: String,
    val lastSuccessfulSyncEpochMs: Long? = null,
)

@Entity(tableName = "recordings")
data class RecordingEntity(
    @androidx.room.PrimaryKey val id: String,
    val title: String,
    val durationMs: Long,
    val year: Int? = null,
    val language: String? = null,
    val musicBrainzRecordingId: String? = null,
    val isrc: String? = null,
)

@Entity(tableName = "artists")
data class ArtistEntity(@androidx.room.PrimaryKey val id: String, val name: String, val sortName: String? = null)

@Entity(
    tableName = "albums",
    foreignKeys = [ForeignKey(entity = ArtistEntity::class, parentColumns = ["id"], childColumns = ["albumArtistId"], onDelete = ForeignKey.SET_NULL)],
    indices = [Index("albumArtistId")],
)
data class AlbumEntity(
    @androidx.room.PrimaryKey val id: String,
    val title: String,
    val albumArtistId: String?,
    val year: Int? = null,
)

@Entity(
    tableName = "track_sources",
    primaryKeys = ["accountId", "remoteId"],
    foreignKeys = [
        ForeignKey(entity = ProviderAccountEntity::class, parentColumns = ["id"], childColumns = ["accountId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = RecordingEntity::class, parentColumns = ["id"], childColumns = ["recordingId"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = AlbumEntity::class, parentColumns = ["id"], childColumns = ["albumId"], onDelete = ForeignKey.SET_NULL),
        ForeignKey(entity = ArtistEntity::class, parentColumns = ["id"], childColumns = ["artistId"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index("accountId"), Index("recordingId"), Index("albumId"), Index("artistId")],
)
data class TrackSourceEntity(
    val accountId: String,
    val remoteId: String,
    val recordingId: String,
    val albumId: String? = null,
    val artistId: String? = null,
    val discNumber: Int? = null,
    val trackNumber: Int? = null,
    val codec: String? = null,
    /** Container-level mime of the source file (e.g. `video/mp4`); null when unknown. */
    val mimeType: String? = null,
    val streamRevision: String? = null,
    val available: Boolean = true,
    /** Opaque provider artwork id; the credentialed URL is built at render time, never stored. */
    val coverArtId: String? = null,
    /** Run that last observed this source. Drives staged deletion without an in-memory id set. */
    val lastSeenRunId: String? = null,
    /** When the server added this track (UTC epoch ms), for "recently added" sorting; null if unknown. */
    val addedAtEpochMs: Long? = null,
)

@Entity(tableName = "playlists")
data class PlaylistEntity(@androidx.room.PrimaryKey val id: String, val name: String, val remoteRevision: String? = null)

@Entity(
    tableName = "playlist_entries",
    foreignKeys = [
        ForeignKey(entity = PlaylistEntity::class, parentColumns = ["id"], childColumns = ["playlistId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = RecordingEntity::class, parentColumns = ["id"], childColumns = ["recordingId"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [Index(value = ["playlistId", "position"], unique = true), Index("recordingId")],
)
data class PlaylistEntryEntity(
    @androidx.room.PrimaryKey val id: String,
    val playlistId: String,
    val recordingId: String,
    val position: Long,
)

@Entity(
    tableName = "history_events",
    foreignKeys = [ForeignKey(entity = RecordingEntity::class, parentColumns = ["id"], childColumns = ["recordingId"], onDelete = ForeignKey.RESTRICT)],
    indices = [Index("recordingId"), Index("occurredAtEpochMs")],
)
data class HistoryEventEntity(
    @androidx.room.PrimaryKey val id: String,
    val recordingId: String,
    val occurredAtEpochMs: Long,
    val playedMs: Long,
    val completed: Boolean,
)

@Entity(
    tableName = "queue_entries",
    foreignKeys = [ForeignKey(entity = RecordingEntity::class, parentColumns = ["id"], childColumns = ["recordingId"], onDelete = ForeignKey.RESTRICT)],
    indices = [Index(value = ["position"], unique = true), Index("recordingId")],
)
data class QueueEntryEntity(
    @androidx.room.PrimaryKey val id: String,
    val recordingId: String,
    val preferredAccountId: String?,
    val position: Long,
    val origin: String,
)

@Entity(tableName = "downloads", indices = [Index(value = ["accountId", "remoteId"], unique = true)])
data class DownloadEntity(
    @androidx.room.PrimaryKey val id: String,
    val accountId: String,
    val remoteId: String,
    val contentRevision: String?,
    val state: String,
    val bytesDownloaded: Long,
    val totalBytes: Long?,
    val localUri: String?
)

@Entity(tableName = "cache_entries", indices = [Index(value = ["cacheKey"], unique = true)])
data class CacheEntryEntity(
    @androidx.room.PrimaryKey val id: String,
    val cacheKey: String,
    val contentRevision: String?,
    val bytes: Long,
    val lastAccessedEpochMs: Long,
    val retentionReason: String,
)

@Entity(tableName = "sync_checkpoints", primaryKeys = ["accountId", "resource"])
data class SyncCheckpointEntity(
    val accountId: String,
    val resource: String,
    val cursor: String?,
    val runId: String?,
    val state: String,
    val updatedAtEpochMs: Long,
    val lastError: String?,
)

@Entity(tableName = "favorites", indices = [Index("pendingSync"), Index(value = ["accountId", "remoteId"])])
data class FavoriteEntity(
    @androidx.room.PrimaryKey val recordingId: String,
    val accountId: String,
    val remoteId: String,
    val starred: Boolean,
    val starredAtEpochMs: Long,
    val pendingSync: Boolean,
)

@Entity(tableName = "outbox", indices = [Index(value = ["operationId"], unique = true), Index("state")])
data class OutboxEntity(
    @androidx.room.PrimaryKey val id: String,
    val operationId: String,
    val accountId: String,
    val kind: String,
    val payload: String,
    val expectedRemoteRevision: String?,
    val resultingRemoteRevision: String?,
    val state: String,
    val attemptCount: Int,
    val nextAttemptAtEpochMs: Long?,
    val lastError: String?,
)
