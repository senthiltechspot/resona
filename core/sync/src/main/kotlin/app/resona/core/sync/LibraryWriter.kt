package app.resona.core.sync

import app.resona.core.data.AlbumEntity
import app.resona.core.data.ArtistEntity
import app.resona.core.data.LibraryDao
import app.resona.core.data.ProviderAccountEntity
import app.resona.core.data.RecordingEntity
import app.resona.core.data.SyncCheckpointEntity
import app.resona.core.data.TrackSourceEntity

/**
 * The subset of persistence [LibrarySyncEngine] needs. Kept as an interface so the engine's state
 * machine can be exercised with an in-memory fake on the JVM without Room or a device.
 */
interface LibraryWriter {
    /**
     * Make sure the account row exists before any source references it.
     *
     * `track_sources.accountId` is a foreign key onto `provider_accounts`, so without this every
     * page write fails the constraint and nothing is ever stored.
     */
    suspend fun ensureAccount(accountId: String, providerId: String, displayName: String)

    suspend fun upsertLibraryGraph(
        artists: List<ArtistEntity>,
        albums: List<AlbumEntity>,
        recordings: List<RecordingEntity>,
        sources: List<TrackSourceEntity>,
    )

    /**
     * Called once, only after the terminal page of a full scan committed successfully: every source
     * this account holds that [runId] did not observe becomes unavailable.
     */
    suspend fun markSourcesMissedByRunUnavailable(accountId: String, runId: String)

    /** How many sources [runId] observed — the scan's own count, valid after a resume. */
    suspend fun sourcesSeenInRun(accountId: String, runId: String): Int

    suspend fun readCheckpoint(accountId: String, resource: String): SyncCheckpointEntity?

    suspend fun writeCheckpoint(checkpoint: SyncCheckpointEntity)
}

/** Binds [LibraryWriter] to the real Room DAO. */
class DaoLibraryWriter(private val dao: LibraryDao) : LibraryWriter {
    override suspend fun ensureAccount(accountId: String, providerId: String, displayName: String) =
        dao.upsertAccount(
            ProviderAccountEntity(
                id = accountId,
                providerId = providerId,
                displayName = displayName,
                // The secret itself lives in the credential store; this is only the handle that
                // names it, and nothing reads it back off this row.
                credentialHandle = "$providerId:$accountId",
            ),
        )

    override suspend fun upsertLibraryGraph(
        artists: List<ArtistEntity>,
        albums: List<AlbumEntity>,
        recordings: List<RecordingEntity>,
        sources: List<TrackSourceEntity>,
    ) = dao.upsertLibraryGraph(artists, albums, recordings, sources)

    override suspend fun markSourcesMissedByRunUnavailable(accountId: String, runId: String) =
        dao.markSourcesMissedByRunUnavailable(accountId, runId)

    override suspend fun sourcesSeenInRun(accountId: String, runId: String): Int =
        dao.sourcesSeenInRun(accountId, runId)

    override suspend fun readCheckpoint(accountId: String, resource: String): SyncCheckpointEntity? =
        dao.checkpoint(accountId, resource)

    override suspend fun writeCheckpoint(checkpoint: SyncCheckpointEntity) =
        dao.upsertCheckpoint(checkpoint)
}
