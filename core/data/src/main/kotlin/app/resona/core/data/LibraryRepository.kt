package app.resona.core.data

import java.util.UUID
import kotlinx.coroutines.flow.Flow

interface LibraryRepository {
    fun recordings(): Flow<List<RecordingEntity>>
    /**
     * The signed-in account's songs. Only its own sources are joined: rows from another account
     * (e.g. a previous server) carry ids and artwork that the current provider cannot resolve.
     */
    fun libraryTracks(accountId: String): Flow<List<LibraryTrackRow>>
    fun queue(): Flow<List<QueueEntryEntity>>
    fun starredRecordingIds(): Flow<List<String>>
    fun offlineRecordingIds(): Flow<List<String>>
    fun recentHistory(accountId: String, limit: Int = 100): Flow<List<LibraryTrackRow>>
    fun listeningTotals(sinceEpochMs: Long): Flow<ListeningTotals>
    fun topTracks(sinceEpochMs: Long, limit: Int = 25): Flow<List<TrackPlayStat>>
    fun topArtists(sinceEpochMs: Long, limit: Int = 15): Flow<List<ArtistPlayStat>>
    fun historyPulse(sinceEpochMs: Long): Flow<List<HistoryPulse>>
    fun downloads(): Flow<List<DownloadEntity>>
    fun blockedSyncCount(): Flow<Int>
    suspend fun discardBlockedSync()
    suspend fun availableSource(recordingId: String): TrackSourceEntity?
    suspend fun completedLocalUri(recordingId: String): String?
    suspend fun saveQueue(rows: List<QueueEntryEntity>)
    suspend fun recordPlayback(
        recordingId: String,
        playedMs: Long,
        completed: Boolean,
        atEpochMs: Long,
    )
    suspend fun clearHistory()
    /** Erase every local copy of the library, queue, history, favorites and outbox (SEN-44). */
    suspend fun clearAllLocalData()
}

class OfflineFirstLibraryRepository(private val dao: LibraryDao) : LibraryRepository {
    override fun recordings(): Flow<List<RecordingEntity>> = dao.observeRecordings()
    override fun libraryTracks(accountId: String): Flow<List<LibraryTrackRow>> = dao.observeLibraryTracks(accountId)
    override fun queue(): Flow<List<QueueEntryEntity>> = dao.observeQueue()
    override fun starredRecordingIds(): Flow<List<String>> = dao.observeStarredRecordingIds()
    override fun offlineRecordingIds(): Flow<List<String>> = dao.observeOfflineRecordingIds()
    override fun recentHistory(accountId: String, limit: Int): Flow<List<LibraryTrackRow>> = dao.observeRecentHistory(accountId, limit)
    override fun listeningTotals(sinceEpochMs: Long): Flow<ListeningTotals> = dao.observeListeningTotals(sinceEpochMs)
    override fun topTracks(sinceEpochMs: Long, limit: Int): Flow<List<TrackPlayStat>> = dao.observeTopTracks(sinceEpochMs, limit)
    override fun topArtists(sinceEpochMs: Long, limit: Int): Flow<List<ArtistPlayStat>> = dao.observeTopArtists(sinceEpochMs, limit)
    override fun historyPulse(sinceEpochMs: Long): Flow<List<HistoryPulse>> = dao.observeHistoryPulse(sinceEpochMs)
    override fun downloads(): Flow<List<DownloadEntity>> = dao.observeDownloads()
    override fun blockedSyncCount(): Flow<Int> = dao.observeBlockedOutboxCount()
    override suspend fun discardBlockedSync() = dao.discardBlockedOutbox()

    override suspend fun availableSource(recordingId: String): TrackSourceEntity? =
        dao.availableSource(recordingId)

    override suspend fun completedLocalUri(recordingId: String): String? =
        dao.completedLocalUri(recordingId)

    override suspend fun saveQueue(rows: List<QueueEntryEntity>) = dao.replaceQueue(rows)

    override suspend fun recordPlayback(
        recordingId: String,
        playedMs: Long,
        completed: Boolean,
        atEpochMs: Long,
    ) = dao.upsertHistoryEvent(
        HistoryEventEntity(
            id = UUID.randomUUID().toString(),
            recordingId = recordingId,
            occurredAtEpochMs = atEpochMs,
            playedMs = playedMs,
            completed = completed,
        ),
    )

    override suspend fun clearHistory() = dao.clearHistory()

    override suspend fun clearAllLocalData() = dao.clearAllLocalData()
}
