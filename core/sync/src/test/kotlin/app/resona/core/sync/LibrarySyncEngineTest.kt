package app.resona.core.sync

import app.resona.core.data.AlbumEntity
import app.resona.core.data.ArtistEntity
import app.resona.core.data.RecordingEntity
import app.resona.core.data.SyncCheckpointEntity
import app.resona.core.data.TrackSourceEntity
import app.resona.core.model.Album
import app.resona.core.model.AlbumId
import app.resona.core.model.Artist
import app.resona.core.model.ArtistId
import app.resona.core.model.ProviderAccountId
import app.resona.core.model.ProviderId
import app.resona.core.model.RecordingId
import app.resona.core.model.Track
import app.resona.core.model.TrackId
import app.resona.core.provider.Capability
import app.resona.core.provider.MusicProvider
import app.resona.core.provider.PageCursor
import app.resona.core.provider.PageRequest
import app.resona.core.provider.ProviderCapabilities
import app.resona.core.provider.ProviderConnection
import app.resona.core.provider.ProviderFailure
import app.resona.core.provider.ProviderPage
import app.resona.core.provider.ProviderResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest

private class FakeWriter(
    /** Mirrors the real `track_sources.accountId` foreign key onto `provider_accounts`. */
    private val enforceAccountForeignKey: Boolean = false,
) : LibraryWriter {
    val sources = linkedMapOf<String, TrackSourceEntity>()
    var markUnseenCalls = 0
    var stagedRunId: String? = null
    val checkpoints = mutableListOf<SyncCheckpointEntity>()
    private val accounts = mutableSetOf<String>()
    var ensureAccountCalls = 0

    override suspend fun ensureAccount(accountId: String, providerId: String, displayName: String) {
        ensureAccountCalls++
        accounts += accountId
    }

    /** Seed a source that a later run may or may not observe again. */
    fun seed(remoteId: String, runId: String?) {
        sources[remoteId] = TrackSourceEntity(
            accountId = "acc",
            remoteId = remoteId,
            recordingId = "rec:$remoteId",
            lastSeenRunId = runId,
        )
    }

    override suspend fun upsertLibraryGraph(
        artists: List<ArtistEntity>,
        albums: List<AlbumEntity>,
        recordings: List<RecordingEntity>,
        sources: List<TrackSourceEntity>,
    ) {
        if (enforceAccountForeignKey) {
            sources.firstOrNull { it.accountId !in accounts }?.let {
                error("FOREIGN KEY constraint failed: no provider_accounts row for ${it.accountId}")
            }
        }
        sources.forEach { this.sources[it.remoteId] = it }
    }

    override suspend fun markSourcesMissedByRunUnavailable(accountId: String, runId: String) {
        markUnseenCalls++
        stagedRunId = runId
        sources.values.filter { it.lastSeenRunId != runId }.forEach {
            sources[it.remoteId] = it.copy(available = false)
        }
    }

    override suspend fun sourcesSeenInRun(accountId: String, runId: String): Int =
        sources.values.count { it.lastSeenRunId == runId }

    override suspend fun readCheckpoint(accountId: String, resource: String): SyncCheckpointEntity? =
        checkpoints.lastOrNull()

    override suspend fun writeCheckpoint(checkpoint: SyncCheckpointEntity) {
        checkpoints += checkpoint
    }
}

private fun track(n: Int): Track {
    val artist = Artist(ArtistId("ar$n"), "Artist $n")
    return Track(
        id = TrackId("t$n"),
        recordingId = RecordingId("mbid:mb$n"),
        providerId = ProviderId("opensubsonic"),
        providerAccountId = ProviderAccountId("acc"),
        providerTrackId = "t$n",
        title = "Track $n",
        artist = artist,
        album = Album(AlbumId("al$n"), "Album $n", artist, 2020),
        durationMs = 180_000,
    )
}

private class FakeProvider(
    private val pages: List<ProviderResult<ProviderPage<Track>>>,
    private val gate: CompletableDeferred<Unit>? = null,
) : MusicProvider {
    override val id = ProviderId("opensubsonic")
    override val accountId = ProviderAccountId("acc")
    override val displayName = "Fake"
    override val capabilities = ProviderCapabilities(browse = Capability.Supported)
    override val connection = MutableStateFlow(ProviderConnection.Connected)
    var calls = 0
    val requestedCursors = mutableListOf<String?>()

    override suspend fun albums(page: PageRequest) = error("unused")
    override suspend fun tracks(albumId: String?, page: PageRequest): ProviderResult<ProviderPage<Track>> {
        gate?.await()
        requestedCursors += page.cursor?.value
        return pages[calls++]
    }
    override suspend fun search(query: String, page: PageRequest) = error("unused")
    override suspend fun streamUri(trackId: TrackId) = error("unused")
}

private fun page(tracks: List<Track>, next: String?) =
    ProviderResult.Success(ProviderPage(tracks, next?.let(::PageCursor), "k"))

class LibrarySyncEngineTest {
    @Test
    fun `full scan writes every source and stages deletion once`() = runTest {
        val writer = FakeWriter()
        val provider = FakeProvider(
            listOf(
                page(listOf(track(1), track(2)), "2"),
                page(listOf(track(3)), null),
            ),
        )
        val outcome = LibrarySyncEngine(writer, pageSize = 2).sync(provider)

        assertEquals(SyncOutcome.Succeeded(3, resumed = false), outcome)
        assertEquals(setOf("t1", "t2", "t3"), writer.sources.keys)
        assertEquals(1, writer.markUnseenCalls)
        assertEquals("succeeded", writer.checkpoints.last().state)
    }

    @Test
    fun `the account row is created before any source references it`() = runTest {
        // Without this the foreign key rejects every page and nothing is ever stored.
        val writer = FakeWriter(enforceAccountForeignKey = true)
        val provider = FakeProvider(listOf(page(listOf(track(1)), null)))

        val outcome = LibrarySyncEngine(writer, pageSize = 1).sync(provider)

        assertEquals(1, writer.ensureAccountCalls)
        assertIs<SyncOutcome.Succeeded>(outcome)
        assertEquals(setOf("t1"), writer.sources.keys)
    }

    @Test
    fun `a storage failure reports Failed instead of hanging in Running`() = runTest {
        val writer = object : LibraryWriter by FakeWriter() {
            override suspend fun upsertLibraryGraph(
                artists: List<ArtistEntity>,
                albums: List<AlbumEntity>,
                recordings: List<RecordingEntity>,
                sources: List<TrackSourceEntity>,
            ) = error("disk is on fire")
        }
        val engine = LibrarySyncEngine(writer, pageSize = 1)

        val outcome = engine.sync(FakeProvider(listOf(page(listOf(track(1)), null))))

        assertIs<SyncOutcome.LocalFailure>(outcome)
        // The stuck "updating your library" spinner was this state never leaving Running.
        assertEquals(SyncState.Failed, engine.state.value)
    }

    @Test
    fun `a failure partway never stages a deletion`() = runTest {
        val writer = FakeWriter()
        val provider = FakeProvider(
            listOf(
                page(listOf(track(1)), "1"),
                ProviderResult.Failure(ProviderFailure.Unavailable),
            ),
        )
        val engine = LibrarySyncEngine(writer, pageSize = 1)
        val outcome = engine.sync(provider)

        assertEquals(SyncOutcome.Failed(ProviderFailure.Unavailable), outcome)
        assertEquals(SyncState.Failed, engine.state.value)
        assertEquals(0, writer.markUnseenCalls)
        assertTrue(writer.sources.containsKey("t1"))
        // The checkpoint stays "running" with its cursor so the next attempt resumes rather than restarts.
        assertEquals("running", writer.checkpoints.last().state)
        assertEquals("1", writer.checkpoints.last().cursor)
    }

    @Test
    fun `a repeated page cursor aborts the scan as malformed`() = runTest {
        val writer = FakeWriter()
        val provider = FakeProvider(
            listOf(page(listOf(track(1)), "loop"), page(listOf(track(2)), "loop")),
        )
        val outcome = LibrarySyncEngine(writer, pageSize = 1).sync(provider)

        val failed = assertIs<SyncOutcome.Failed>(outcome)
        assertIs<ProviderFailure.MalformedData>(failed.reason)
        assertEquals(0, writer.markUnseenCalls)
    }

    @Test
    fun `an interrupted scan resumes from the last committed cursor`() = runTest {
        val writer = FakeWriter()
        val interrupted = FakeProvider(
            listOf(
                page(listOf(track(1)), "1"),
                ProviderResult.Failure(ProviderFailure.Unavailable),
            ),
        )
        LibrarySyncEngine(writer, pageSize = 1).sync(interrupted)
        val runIdBefore = writer.checkpoints.last().runId

        // A new engine instance stands in for a restarted process: nothing carries over but the DB.
        val resumed = FakeProvider(listOf(page(listOf(track(2)), null)))
        val outcome = LibrarySyncEngine(writer, pageSize = 1).sync(resumed)

        assertEquals(listOf<String?>("1"), resumed.requestedCursors)
        assertEquals(SyncOutcome.Succeeded(2, resumed = true), outcome)
        assertEquals(runIdBefore, writer.stagedRunId) // same run: page 1's work is not re-scanned or dropped
        assertEquals(setOf("t1", "t2"), writer.sources.keys)
    }

    @Test
    fun `staged deletion only touches sources the run never saw`() = runTest {
        val writer = FakeWriter()
        writer.seed("gone", runId = "an-older-run")
        val provider = FakeProvider(listOf(page(listOf(track(1)), null)))

        LibrarySyncEngine(writer, pageSize = 1).sync(provider)

        assertEquals(false, writer.sources.getValue("gone").available)
        assertTrue(writer.sources.getValue("t1").available)
    }

    @Test
    fun `a 404 mid-scan leaves already-committed pages intact`() = runTest {
        val writer = FakeWriter()
        writer.seed("existing", runId = "an-older-run")
        val provider = FakeProvider(
            listOf(
                page(listOf(track(1)), "1"),
                ProviderResult.Failure(ProviderFailure.NotFound),
            ),
        )

        val outcome = LibrarySyncEngine(writer, pageSize = 1).sync(provider)

        assertEquals(SyncOutcome.Failed(ProviderFailure.NotFound), outcome)
        assertTrue(writer.sources.getValue("existing").available) // nothing staged
        assertTrue(writer.sources.containsKey("t1"))
    }

    @Test
    fun `duplicate and out of order pages remain idempotent`() = runTest {
        val writer = FakeWriter()
        val provider = FakeProvider(
            listOf(
                page(listOf(track(2), track(1)), "next"),
                page(listOf(track(1), track(2)), null),
            ),
        )

        val outcome = LibrarySyncEngine(writer, pageSize = 2).sync(provider)

        assertIs<SyncOutcome.Succeeded>(outcome)
        assertEquals(setOf("t1", "t2"), writer.sources.keys)
        assertEquals(2, writer.sources.size)
    }

    @Test
    fun `overlapping runs are serialized`() = runTest {
        val writer = FakeWriter()
        val gate = CompletableDeferred<Unit>()
        val provider = FakeProvider(listOf(page(listOf(track(1)), null)), gate)
        val engine = LibrarySyncEngine(writer)

        val first = async { engine.sync(provider) }
        testScheduler.runCurrent() // let the first run acquire the lock and park on the gate

        val second = engine.sync(provider)
        assertEquals(SyncOutcome.AlreadyRunning, second)

        gate.complete(Unit)
        testScheduler.runCurrent()
        assertIs<SyncOutcome.Succeeded>(first.await())
    }
}
