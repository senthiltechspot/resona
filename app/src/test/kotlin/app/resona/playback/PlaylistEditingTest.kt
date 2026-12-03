package app.resona.playback

import app.resona.core.data.OutboxEntity
import app.resona.core.model.ProviderAccountId
import app.resona.core.model.ProviderId
import app.resona.core.model.TrackId
import app.resona.core.provider.Capability
import app.resona.core.provider.PageRequest
import app.resona.core.provider.PlaylistProvider
import app.resona.core.provider.ProviderCapabilities
import app.resona.core.provider.ProviderConnection
import app.resona.core.provider.ProviderFailure
import app.resona.core.provider.ProviderResult
import app.resona.core.provider.RemotePlaylist
import app.resona.core.sync.OutboxResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest

private class FakePlaylistProvider(
    private val result: ProviderResult<RemotePlaylist> = ProviderResult.Success(RemotePlaylist("p1", "Mix", "rev-2")),
    private val deleteResult: ProviderResult<Unit> = ProviderResult.Success(Unit),
) : PlaylistProvider {
    override val id = ProviderId("opensubsonic")
    override val accountId = ProviderAccountId("acc")
    override val displayName = "Fake"
    override val capabilities = ProviderCapabilities(playlistWrite = Capability.Supported)
    override val connection = MutableStateFlow(ProviderConnection.Connected)

    var replacedWith: List<String>? = null
    var renamedTo: String? = null
    var deleted: String? = null
    var created: String? = null

    override suspend fun albums(page: PageRequest) = error("unused")
    override suspend fun tracks(albumId: String?, page: PageRequest) = error("unused")
    override suspend fun search(query: String, page: PageRequest) = error("unused")
    override suspend fun streamUri(trackId: TrackId) = error("unused")
    override suspend fun playlists(page: PageRequest) = error("unused")
    override suspend fun playlistTracks(playlistId: String, page: PageRequest) = error("unused")

    override suspend fun replacePlaylistEntries(
        playlistId: String,
        expectedRevision: String?,
        remoteTrackIds: List<String>,
    ): ProviderResult<RemotePlaylist> {
        replacedWith = remoteTrackIds
        return result
    }

    override suspend fun createPlaylist(name: String): ProviderResult<RemotePlaylist> {
        created = name
        return result
    }

    override suspend fun renamePlaylist(playlistId: String, name: String): ProviderResult<RemotePlaylist> {
        renamedTo = name
        return result
    }

    override suspend fun deletePlaylist(playlistId: String): ProviderResult<Unit> {
        deleted = playlistId
        return deleteResult
    }
}

private fun op(kind: String, payload: String, expected: String? = null) = OutboxEntity(
    id = "op",
    operationId = "op",
    accountId = "acc",
    kind = kind,
    payload = payload,
    expectedRemoteRevision = expected,
    resultingRemoteRevision = null,
    state = "Pending",
    attemptCount = 0,
    nextAttemptAtEpochMs = null,
    lastError = null,
)

class PlaylistEditingTest {
    @Test fun `a rename applies and carries the new revision back`() = runTest {
        val provider = FakePlaylistProvider()
        val result = PlaylistRenameHandler { provider }.handle(op(PlaylistOps.RENAME, "p1\nRoad trip"))

        assertEquals("Road trip", provider.renamedTo)
        assertEquals(OutboxResult.Applied("rev-2"), result)
    }

    @Test fun `a rename with an empty name fails permanently instead of retrying forever`() = runTest {
        val provider = FakePlaylistProvider()
        val result = PlaylistRenameHandler { provider }.handle(op(PlaylistOps.RENAME, "p1\n   "))

        assertEquals(OutboxResult.PermanentFailure, result)
        assertEquals(null, provider.renamedTo)
    }

    @Test fun `deleting a playlist the server already lost counts as applied`() = runTest {
        val provider = FakePlaylistProvider(deleteResult = ProviderResult.Failure(ProviderFailure.NotFound))
        val result = PlaylistDeleteHandler { provider }.handle(op(PlaylistOps.DELETE, "p1"))

        assertEquals(OutboxResult.Applied(null), result)
    }

    @Test fun `a stale revision parks the operation for the user instead of forcing the write`() = runTest {
        val provider = FakePlaylistProvider(
            result = ProviderResult.Failure(ProviderFailure.Remote(409, "Playlist changed on server")),
        )
        val result = PlaylistReplaceHandler { provider }.handle(op(PlaylistOps.REPLACE, "p1\na,b", "rev-1"))

        assertEquals(OutboxResult.NeedsUser, result)
    }

    @Test fun `a rate limit is retried with the server's own delay`() = runTest {
        val provider = FakePlaylistProvider(result = ProviderResult.Failure(ProviderFailure.RateLimited(5_000)))
        val result = PlaylistCreateHandler { provider }.handle(op(PlaylistOps.CREATE, "New mix"))

        assertEquals(OutboxResult.Retry(5_000), result)
    }

    @Test fun `authentication and permission failures require user action`() = runTest {
        val auth = FakePlaylistProvider(result = ProviderResult.Failure(ProviderFailure.AuthenticationRequired))
        val forbidden = FakePlaylistProvider(result = ProviderResult.Failure(ProviderFailure.Forbidden))

        assertEquals(OutboxResult.NeedsUser, PlaylistCreateHandler { auth }.handle(op(PlaylistOps.CREATE, "Auth")))
        assertEquals(OutboxResult.NeedsUser, PlaylistCreateHandler { forbidden }.handle(op(PlaylistOps.CREATE, "Forbidden")))
    }

    @Test fun `transport and missing-resource failures do not become infinite retries`() = runTest {
        val unavailable = FakePlaylistProvider(result = ProviderResult.Failure(ProviderFailure.Unavailable))
        val missing = FakePlaylistProvider(result = ProviderResult.Failure(ProviderFailure.NotFound))

        assertEquals(OutboxResult.Retry(null), PlaylistCreateHandler { unavailable }.handle(op(PlaylistOps.CREATE, "Retry")))
        assertEquals(OutboxResult.PermanentFailure, PlaylistCreateHandler { missing }.handle(op(PlaylistOps.CREATE, "Missing")))
    }

    @Test fun `no signed-in provider parks the operation rather than dropping it`() = runTest {
        assertIs<OutboxResult>(PlaylistCreateHandler { null }.handle(op(PlaylistOps.CREATE, "x")))
        assertEquals(OutboxResult.NeedsUser, PlaylistCreateHandler { null }.handle(op(PlaylistOps.CREATE, "x")))
    }

    @Test fun `reorder moves an entry and clamps an out-of-range target`() {
        val ids = listOf("a", "b", "c", "d")
        assertEquals(listOf("b", "a", "c", "d"), reorder(ids, from = 0, to = 1))
        assertEquals(listOf("b", "c", "d", "a"), reorder(ids, from = 0, to = 99))
        assertEquals(listOf("d", "a", "b", "c"), reorder(ids, from = 3, to = -4))
    }

    @Test fun `reorder writes nothing when the move changes nothing`() {
        val ids = listOf("a", "b")
        assertEquals(null, reorder(ids, from = 1, to = 1))
        assertEquals(null, reorder(ids, from = 5, to = 0))
        assertEquals(null, reorder(emptyList(), from = 0, to = 0))
    }

    @Test fun `bulk removal preserves unselected duplicate entries`() {
        val entries = listOf("intro", "repeat", "bridge", "repeat")

        assertEquals(listOf("intro", "bridge", "repeat"), removeIndices(entries, setOf(1)))
    }

    @Test fun `every operation kind has a handler`() {
        val handlers = playlistHandlers { null }
        assertEquals(
            setOf(PlaylistOps.REPLACE, PlaylistOps.CREATE, PlaylistOps.RENAME, PlaylistOps.DELETE),
            handlers.keys,
        )
    }
}
