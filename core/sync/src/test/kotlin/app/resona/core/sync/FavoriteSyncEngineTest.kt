package app.resona.core.sync

import app.resona.core.data.FavoriteEntity
import app.resona.core.model.ProviderAccountId
import app.resona.core.model.ProviderId
import app.resona.core.model.TrackId
import app.resona.core.provider.Capability
import app.resona.core.provider.FavoritesProvider
import app.resona.core.provider.MusicProvider
import app.resona.core.provider.PageRequest
import app.resona.core.provider.ProviderCapabilities
import app.resona.core.provider.ProviderConnection
import app.resona.core.provider.ProviderFailure
import app.resona.core.provider.ProviderResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest

private class FakeFavoritesStore : FavoritesStore {
    val rows = linkedMapOf<String, FavoriteEntity>()
    override suspend fun read(recordingId: String) = rows[recordingId]
    override suspend fun write(favorite: FavoriteEntity) { rows[favorite.recordingId] = favorite }
    override suspend fun clearPending(recordingId: String, stamp: Long) {
        rows[recordingId]?.takeIf { it.starredAtEpochMs == stamp }?.let {
            rows[recordingId] = it.copy(pendingSync = false)
        }
    }
    override suspend fun pending(limit: Int) = rows.values.filter { it.pendingSync }.take(limit)
}

private class FakeFavoritesProvider(private val failTimes: Int = 0) : FavoritesProvider, MusicProvider {
    override val id = ProviderId("opensubsonic")
    override val accountId = ProviderAccountId("acc")
    override val displayName = "Fake"
    override val capabilities = ProviderCapabilities(favorites = Capability.Supported)
    override val connection = MutableStateFlow(ProviderConnection.Connected)
    var calls = 0
    override suspend fun albums(page: PageRequest) = error("unused")
    override suspend fun tracks(albumId: String?, page: PageRequest) = error("unused")
    override suspend fun search(query: String, page: PageRequest) = error("unused")
    override suspend fun streamUri(trackId: TrackId) = error("unused")
    override suspend fun setFavorite(trackId: TrackId, favorite: Boolean): ProviderResult<Unit> {
        calls++
        return if (calls <= failTimes) ProviderResult.Failure(ProviderFailure.Unavailable)
        else ProviderResult.Success(Unit)
    }
}

class FavoriteSyncEngineTest {
    @Test
    fun `successful toggle clears the pending flag`() = runTest {
        val store = FakeFavoritesStore()
        val engine = FavoriteSyncEngine(store) { 100L }
        val synced = engine.toggle(FakeFavoritesProvider(), "rec1", "song1", "acc", starred = true)

        assertTrue(synced)
        assertEquals(true, store.rows["rec1"]!!.starred)
        assertFalse(store.rows["rec1"]!!.pendingSync)
    }

    @Test
    fun `offline toggle is kept locally and retried later`() = runTest {
        val store = FakeFavoritesStore()
        val provider = FakeFavoritesProvider(failTimes = 1)
        val engine = FavoriteSyncEngine(store) { 100L }

        val synced = engine.toggle(provider, "rec1", "song1", "acc", starred = true)
        assertFalse(synced)
        assertTrue(store.rows["rec1"]!!.pendingSync)
        assertTrue(store.rows["rec1"]!!.starred) // choice preserved

        val stillPending = engine.pushPending(provider)
        assertEquals(0, stillPending)
        assertFalse(store.rows["rec1"]!!.pendingSync)
    }
}
