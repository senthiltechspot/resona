package app.resona.core.data

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface LibraryDao {
    @Upsert suspend fun upsertAccount(value: ProviderAccountEntity)
    @Upsert suspend fun upsertArtists(values: List<ArtistEntity>)
    @Upsert suspend fun upsertAlbums(values: List<AlbumEntity>)
    @Upsert suspend fun upsertRecordings(values: List<RecordingEntity>)
    @Upsert suspend fun upsertSources(values: List<TrackSourceEntity>)
    @Upsert suspend fun upsertPlaylist(value: PlaylistEntity)
    @Upsert suspend fun upsertPlaylistEntries(values: List<PlaylistEntryEntity>)
    @Upsert suspend fun upsertQueueEntries(values: List<QueueEntryEntity>)
    @Upsert suspend fun upsertCheckpoint(value: SyncCheckpointEntity)
    @Upsert suspend fun upsertOutbox(value: OutboxEntity)

    @Upsert suspend fun upsertHistoryEvent(value: HistoryEventEntity)

    /**
     * Distinct recordings, most-recently-played first. Grouped by recording (not by history row) so
     * a track played many times appears once — repeated rows here also crash a keyed LazyColumn.
     */
    @Query(
        """
        SELECT r.id AS recordingId, r.title AS title, r.durationMs AS durationMs,
               ar.name AS artistName, al.title AS albumTitle,
               ts.remoteId AS remoteId, ts.accountId AS accountId, ts.coverArtId AS coverArtId,
               ts.albumId AS albumId, ts.artistId AS artistId, al.year AS albumYear,
               ts.mimeType AS mimeType,
               (SELECT MAX(s2.addedAtEpochMs) FROM track_sources s2 WHERE s2.recordingId = r.id AND s2.accountId = :accountId) AS addedAtEpochMs
        FROM history_events h
        JOIN recordings r ON r.id = h.recordingId
        JOIN track_sources ts ON ts.recordingId = r.id AND ts.accountId = :accountId
        LEFT JOIN artists ar ON ar.id = ts.artistId
        LEFT JOIN albums al ON al.id = ts.albumId
        GROUP BY r.id
        ORDER BY MAX(h.occurredAtEpochMs) DESC
        LIMIT :limit
        """,
    )
    fun observeRecentHistory(accountId: String, limit: Int): Flow<List<LibraryTrackRow>>

    // --- Listening stats (computed locally from history_events; no data leaves the device). The
    // `GROUP BY recordingId` subquery picks one source per recording so a play is not multiplied
    // by the number of accounts that carry the track. ---

    @Query(
        """
        SELECT COUNT(*) AS plays,
               COALESCE(SUM(h.playedMs), 0) AS totalMs,
               COUNT(DISTINCT h.recordingId) AS tracks,
               COUNT(DISTINCT s.artistId) AS artists,
               COALESCE(SUM(h.completed), 0) AS completed
        FROM history_events h
        LEFT JOIN (SELECT recordingId, artistId, albumId, coverArtId, accountId, remoteId
                   FROM track_sources GROUP BY recordingId) s ON s.recordingId = h.recordingId
        WHERE h.occurredAtEpochMs >= :sinceEpochMs
        """,
    )
    fun observeListeningTotals(sinceEpochMs: Long): Flow<ListeningTotals>

    @Query(
        """
        SELECT r.id AS recordingId, r.title AS title, ar.name AS artistName,
               s.coverArtId AS coverArtId, s.accountId AS accountId, s.remoteId AS remoteId,
               r.durationMs AS durationMs,
               COUNT(*) AS playCount, COALESCE(SUM(h.playedMs), 0) AS totalMs
        FROM history_events h
        JOIN recordings r ON r.id = h.recordingId
        LEFT JOIN (SELECT recordingId, artistId, albumId, coverArtId, accountId, remoteId
                   FROM track_sources GROUP BY recordingId) s ON s.recordingId = h.recordingId
        LEFT JOIN artists ar ON ar.id = s.artistId
        WHERE h.occurredAtEpochMs >= :sinceEpochMs
        GROUP BY r.id
        ORDER BY playCount DESC, totalMs DESC
        LIMIT :limit
        """,
    )
    fun observeTopTracks(sinceEpochMs: Long, limit: Int): Flow<List<TrackPlayStat>>

    @Query(
        """
        SELECT s.artistId AS artistId, ar.name AS artistName,
               COUNT(*) AS playCount, COALESCE(SUM(h.playedMs), 0) AS totalMs,
               COUNT(DISTINCT h.recordingId) AS trackCount
        FROM history_events h
        JOIN (SELECT recordingId, artistId, albumId, coverArtId, accountId, remoteId
              FROM track_sources GROUP BY recordingId) s ON s.recordingId = h.recordingId
        JOIN artists ar ON ar.id = s.artistId
        WHERE h.occurredAtEpochMs >= :sinceEpochMs
        GROUP BY s.artistId
        ORDER BY playCount DESC, totalMs DESC
        LIMIT :limit
        """,
    )
    fun observeTopArtists(sinceEpochMs: Long, limit: Int): Flow<List<ArtistPlayStat>>

    @Query("SELECT occurredAtEpochMs AS occurredAtEpochMs, playedMs AS playedMs, completed AS completed FROM history_events WHERE occurredAtEpochMs >= :sinceEpochMs")
    fun observeHistoryPulse(sinceEpochMs: Long): Flow<List<HistoryPulse>>

    @Query("DELETE FROM history_events")
    suspend fun clearHistory()

    @Query("SELECT * FROM recordings ORDER BY title COLLATE NOCASE, id")
    fun observeRecordings(): Flow<List<RecordingEntity>>

    @Query(
        """
        SELECT r.id AS recordingId, r.title AS title, r.durationMs AS durationMs,
               ar.name AS artistName, al.title AS albumTitle,
               ts.remoteId AS remoteId, ts.accountId AS accountId, ts.coverArtId AS coverArtId,
               ts.albumId AS albumId, ts.artistId AS artistId, al.year AS albumYear,
               ts.mimeType AS mimeType,
               (SELECT MAX(s2.addedAtEpochMs) FROM track_sources s2 WHERE s2.recordingId = r.id AND s2.accountId = :accountId) AS addedAtEpochMs
        FROM recordings r
        JOIN track_sources ts ON ts.recordingId = r.id AND ts.available = 1 AND ts.accountId = :accountId
        LEFT JOIN artists ar ON ar.id = ts.artistId
        LEFT JOIN albums al ON al.id = ts.albumId
        GROUP BY r.id
        ORDER BY r.title COLLATE NOCASE, r.id
        """,
    )
    fun observeLibraryTracks(accountId: String): Flow<List<LibraryTrackRow>>

    @Query(
        "SELECT * FROM track_sources WHERE recordingId = :recordingId AND available = 1 " +
            "ORDER BY accountId LIMIT 1",
    )
    suspend fun availableSource(recordingId: String): TrackSourceEntity?

    @Query("SELECT COUNT(*) FROM recordings")
    suspend fun recordingCount(): Int

    @Query("SELECT * FROM playlist_entries WHERE playlistId = :playlistId ORDER BY position, id")
    suspend fun playlistEntries(playlistId: String): List<PlaylistEntryEntity>

    @Query("SELECT * FROM queue_entries ORDER BY position, id")
    fun observeQueue(): Flow<List<QueueEntryEntity>>

    @Query("SELECT * FROM sync_checkpoints WHERE accountId = :accountId AND resource = :resource")
    suspend fun checkpoint(accountId: String, resource: String): SyncCheckpointEntity?

    @Query("SELECT * FROM outbox WHERE state IN (:states) AND (nextAttemptAtEpochMs IS NULL OR nextAttemptAtEpochMs <= :nowEpochMs) ORDER BY rowid LIMIT :limit")
    suspend fun readyOutbox(states: List<String>, nowEpochMs: Long, limit: Int): List<OutboxEntity>

    /** Re-queue rows left mid-flight by a process death so they are retried. */
    @Query("UPDATE outbox SET state = 'Pending' WHERE state = 'Sending'")
    suspend fun requeueStuckOutbox()

    @Query("SELECT COUNT(*) FROM outbox WHERE state = 'NeedsUserAction'")
    fun observeBlockedOutboxCount(): Flow<Int>

    @Query("DELETE FROM outbox WHERE state = 'NeedsUserAction'")
    suspend fun discardBlockedOutbox()

    @Query("SELECT COUNT(*) FROM track_sources WHERE accountId = :accountId")
    suspend fun sourceCount(accountId: String): Int

    /**
     * Stage deletions for a completed scan. Keyed on the run id rather than a list of seen remote
     * ids: binding one variable per track would exceed SQLite's parameter limit on a real library,
     * and it lets a scan resume across process death without holding the id set in memory.
     */
    @Query("UPDATE track_sources SET available = 0 WHERE accountId = :accountId AND (lastSeenRunId IS NULL OR lastSeenRunId != :runId)")
    suspend fun markSourcesMissedByRunUnavailable(accountId: String, runId: String)

    @Query("SELECT COUNT(*) FROM track_sources WHERE accountId = :accountId AND lastSeenRunId = :runId")
    suspend fun sourcesSeenInRun(accountId: String, runId: String): Int

    @Query("DELETE FROM provider_accounts WHERE id = :accountId")
    suspend fun deleteAccountRow(accountId: String)

    @Query("DELETE FROM recordings WHERE id NOT IN (SELECT DISTINCT recordingId FROM track_sources)")
    suspend fun deleteOrphanRecordings()

    @Query("DELETE FROM playlist_entries")
    suspend fun deleteAllPlaylistEntries()

    /** Wipe every local copy of the library, queue, history, favorites and outbox. The server
     *  account is untouched — only what Resona downloaded or recorded locally disappears (SEN-44). */
    @Transaction
    suspend fun clearAllLocalData() {
        clearQueue()
        deleteAllPlaylistEntries()
        clearHistory()
        deleteAllFavorites()
        deleteAllDownloads()
        discardBlockedOutbox()
        deleteAllSources()
        deleteOrphanRecordings()
        deleteAllArtists()
        deleteAllAlbums()
        deleteAllRecordings()
        deleteAllPlaylists()
        deleteAllSyncCheckpoints()
    }

    @Query("DELETE FROM artists")
    suspend fun deleteAllArtists()

    @Query("DELETE FROM albums")
    suspend fun deleteAllAlbums()

    @Query("DELETE FROM recordings")
    suspend fun deleteAllRecordings()

    @Query("DELETE FROM playlists")
    suspend fun deleteAllPlaylists()

    @Query("DELETE FROM sync_checkpoints")
    suspend fun deleteAllSyncCheckpoints()

    @Query("DELETE FROM queue_entries")
    suspend fun clearQueue()

    @Query("DELETE FROM favorites")
    suspend fun deleteAllFavorites()

    @Query("DELETE FROM downloads")
    suspend fun deleteAllDownloads()

    @Query("DELETE FROM track_sources")
    suspend fun deleteAllSources()

    @Transaction
    suspend fun upsertLibraryPage(recordings: List<RecordingEntity>, sources: List<TrackSourceEntity>) {
        upsertRecordings(recordings)
        upsertSources(sources)
    }

    /** Commit a sync page as one unit: parents (artists, albums) before children (recordings, sources). */
    @Transaction
    suspend fun upsertLibraryGraph(
        artists: List<ArtistEntity>,
        albums: List<AlbumEntity>,
        recordings: List<RecordingEntity>,
        sources: List<TrackSourceEntity>,
    ) {
        if (artists.isNotEmpty()) upsertArtists(artists)
        if (albums.isNotEmpty()) upsertAlbums(albums)
        upsertRecordings(recordings)
        upsertSources(sources)
    }

    @Transaction
    suspend fun removeAccountAndOrphanRecordings(accountId: String) {
        deleteAccountRow(accountId)
        deleteOrphanRecordings()
    }

    @Transaction
    suspend fun replacePlaylistEntries(playlistId: String, entries: List<PlaylistEntryEntity>) {
        deletePlaylistEntries(playlistId)
        upsertPlaylistEntries(entries)
    }

    @Query("DELETE FROM playlist_entries WHERE playlistId = :playlistId")
    suspend fun deletePlaylistEntries(playlistId: String)

    @Upsert suspend fun upsertFavorite(value: FavoriteEntity)

    @Upsert suspend fun upsertDownload(value: DownloadEntity)

    @Query("SELECT * FROM downloads")
    suspend fun allDownloaded(): List<DownloadEntity>

    @Query("SELECT * FROM downloads WHERE accountId = :accountId AND remoteId = :remoteId")
    suspend fun download(accountId: String, remoteId: String): DownloadEntity?

    @Query("SELECT * FROM downloads WHERE state = :state ORDER BY rowid LIMIT :limit")
    suspend fun downloadsInState(state: String, limit: Int): List<DownloadEntity>

    @Query("SELECT * FROM downloads ORDER BY rowid")
    fun observeDownloads(): Flow<List<DownloadEntity>>

    @Query(
        """
        SELECT d.localUri FROM downloads d
        JOIN track_sources ts ON ts.accountId = d.accountId AND ts.remoteId = d.remoteId
        WHERE ts.recordingId = :recordingId AND d.state = 'Completed' AND d.localUri IS NOT NULL
        LIMIT 1
        """,
    )
    suspend fun completedLocalUri(recordingId: String): String?

    @Query("DELETE FROM downloads WHERE accountId = :accountId AND remoteId = :remoteId")
    suspend fun deleteDownload(accountId: String, remoteId: String)

    @Query(
        """
        SELECT DISTINCT ts.recordingId FROM downloads d
        JOIN track_sources ts ON ts.accountId = d.accountId AND ts.remoteId = d.remoteId
        WHERE d.state = 'Completed'
        """,
    )
    fun observeOfflineRecordingIds(): Flow<List<String>>

    @Query("SELECT * FROM favorites WHERE recordingId = :recordingId")
    suspend fun favorite(recordingId: String): FavoriteEntity?

    @Query("SELECT recordingId FROM favorites WHERE starred = 1")
    fun observeStarredRecordingIds(): Flow<List<String>>

    @Query("SELECT * FROM favorites WHERE pendingSync = 1 ORDER BY starredAtEpochMs LIMIT :limit")
    suspend fun pendingFavorites(limit: Int): List<FavoriteEntity>

    @Query("UPDATE favorites SET pendingSync = 0 WHERE recordingId = :recordingId AND starredAtEpochMs = :stamp")
    suspend fun clearFavoritePending(recordingId: String, stamp: Long)

    /** Replace the whole persisted queue in one transaction. */
    @Transaction
    suspend fun replaceQueue(entries: List<QueueEntryEntity>) {
        clearQueue()
        if (entries.isNotEmpty()) upsertQueueEntries(entries)
    }
}

/** Aggregate listening totals over a time window. */
data class ListeningTotals(
    val plays: Int = 0,
    val totalMs: Long = 0,
    val tracks: Int = 0,
    val artists: Int = 0,
    val completed: Int = 0,
)

/** A track ranked by how often / how long it was played in a window. */
data class TrackPlayStat(
    val recordingId: String,
    val title: String,
    val artistName: String?,
    val coverArtId: String?,
    val accountId: String?,
    val remoteId: String?,
    val durationMs: Long,
    val playCount: Int,
    val totalMs: Long,
)

/** An artist ranked by plays in a window. */
data class ArtistPlayStat(
    val artistId: String?,
    val artistName: String?,
    val playCount: Int,
    val totalMs: Long,
    val trackCount: Int,
)

/** Minimal history row for time-of-day / streak charts computed in the app. */
data class HistoryPulse(
    val occurredAtEpochMs: Long,
    val playedMs: Long,
    val completed: Boolean,
)

/** Read-only projection joining a recording to one available source for display and playback. */
data class LibraryTrackRow(
    val recordingId: String,
    val title: String,
    val durationMs: Long,
    val artistName: String?,
    val albumTitle: String?,
    val remoteId: String,
    val accountId: String,
    val coverArtId: String? = null,
    val albumId: String? = null,
    val artistId: String? = null,
    val albumYear: Int? = null,
    /** Newest "added" time across this recording's sources (UTC epoch ms); null if unknown. */
    val addedAtEpochMs: Long? = null,
    /** Container-level mime of the source file (e.g. `video/mp4`); null when unknown. */
    val mimeType: String? = null,
)
