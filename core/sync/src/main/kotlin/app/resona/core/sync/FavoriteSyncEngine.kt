package app.resona.core.sync

import app.resona.core.data.FavoriteEntity
import app.resona.core.data.LibraryDao
import app.resona.core.model.TrackId
import app.resona.core.provider.FavoritesProvider
import app.resona.core.provider.ProviderResult

/** Persistence surface for favorites, kept narrow so the engine is testable without Room. */
interface FavoritesStore {
    suspend fun read(recordingId: String): FavoriteEntity?
    suspend fun write(favorite: FavoriteEntity)
    suspend fun clearPending(recordingId: String, stamp: Long)
    suspend fun pending(limit: Int): List<FavoriteEntity>
}

class DaoFavoritesStore(private val dao: LibraryDao) : FavoritesStore {
    override suspend fun read(recordingId: String) = dao.favorite(recordingId)
    override suspend fun write(favorite: FavoriteEntity) = dao.upsertFavorite(favorite)
    override suspend fun clearPending(recordingId: String, stamp: Long) =
        dao.clearFavoritePending(recordingId, stamp)
    override suspend fun pending(limit: Int) = dao.pendingFavorites(limit)
}

/**
 * Local-first favorites. A toggle is written immediately with `pendingSync = true`, then pushed to
 * the server; the pending flag clears only on a confirmed push, so a failed or offline toggle is
 * retried later by [pushPending] without the UI ever losing the user's choice.
 */
class FavoriteSyncEngine(
    private val store: FavoritesStore,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    suspend fun toggle(
        provider: FavoritesProvider,
        recordingId: String,
        remoteId: String,
        accountId: String,
        starred: Boolean,
    ): Boolean {
        val stamp = clock()
        store.write(
            FavoriteEntity(recordingId, accountId, remoteId, starred, stamp, pendingSync = true),
        )
        return push(provider, recordingId, remoteId, starred, stamp)
    }

    /** Re-attempt every unsynced favorite. Returns the count still pending afterwards. */
    suspend fun pushPending(provider: FavoritesProvider, limit: Int = 100): Int {
        var stillPending = 0
        for (favorite in store.pending(limit)) {
            val ok = push(provider, favorite.recordingId, favorite.remoteId, favorite.starred, favorite.starredAtEpochMs)
            if (!ok) stillPending++
        }
        return stillPending
    }

    private suspend fun push(
        provider: FavoritesProvider,
        recordingId: String,
        remoteId: String,
        starred: Boolean,
        stamp: Long,
    ): Boolean = when (provider.setFavorite(TrackId(remoteId), starred)) {
        is ProviderResult.Success -> {
            store.clearPending(recordingId, stamp)
            true
        }
        is ProviderResult.Failure -> false
    }
}
