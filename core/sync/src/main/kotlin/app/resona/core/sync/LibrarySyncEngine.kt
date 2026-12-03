package app.resona.core.sync

import app.resona.core.data.AlbumEntity
import app.resona.core.data.ArtistEntity
import app.resona.core.data.RecordingEntity
import app.resona.core.data.SyncCheckpointEntity
import app.resona.core.data.TrackSourceEntity
import app.resona.core.model.Track
import app.resona.core.provider.MusicProvider
import app.resona.core.provider.PageCursor
import app.resona.core.provider.PageRequest
import app.resona.core.provider.ProviderFailure
import app.resona.core.provider.ProviderResult
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex

/** Sync lifecycle from SEN-37: Idle → Running → Succeeded / Failed / Cancelled. */
enum class SyncState { Idle, Running, Succeeded, Failed, Cancelled }

sealed interface SyncOutcome {
    /**
     * A full scan completed and sources this run never saw were staged unavailable.
     * [resumed] is true when the scan continued an interrupted run rather than starting over.
     */
    data class Succeeded(val sourcesSeen: Int, val resumed: Boolean = false) : SyncOutcome
    data class Failed(val reason: ProviderFailure) : SyncOutcome
    /** The scan reached the device but could not be stored — a database or disk problem. */
    data class LocalFailure(val message: String) : SyncOutcome
    /** Another run holds the lock; this call did nothing. */
    data object AlreadyRunning : SyncOutcome
}

/**
 * Checkpoint key. Bumped when the paging strategy changes: a cursor written by an older strategy
 * means something different to the new one, and resuming across that boundary would skip pages and
 * then stage those sources as deleted. A new key simply starts a clean full scan.
 */
private const val RESOURCE = "library:v2"
private const val STATE_RUNNING = "running"

/**
 * Full-library scan into the offline store.
 *
 * Deletions are staged on the run id: every page stamps its sources with the current run, and only
 * after the terminal page commits does anything the run never saw become unavailable. A scan that
 * fails or is killed partway therefore removes nothing, and — because the run id and cursor live in
 * the checkpoint rather than in memory — the next call **resumes from the last committed page**
 * instead of rescanning from the start. Overlapping runs are serialized; a repeated page cursor
 * aborts the scan as malformed.
 */
class LibrarySyncEngine(
    private val writer: LibraryWriter,
    private val pageSize: Int = 200,
    private val clock: () -> Long = System::currentTimeMillis,
    private val newRunId: () -> String = { UUID.randomUUID().toString() },
) {
    private val lock = Mutex()
    private val _state = MutableStateFlow(SyncState.Idle)
    val state: StateFlow<SyncState> = _state.asStateFlow()

    suspend fun sync(provider: MusicProvider): SyncOutcome {
        if (!lock.tryLock()) return SyncOutcome.AlreadyRunning
        val accountId = provider.accountId.value
        _state.value = SyncState.Running

        val previous = runCatching { writer.readCheckpoint(accountId, RESOURCE) }.getOrNull()
        val resuming = previous?.state == STATE_RUNNING && previous.runId != null && previous.cursor != null
        val runId = if (resuming) previous!!.runId!! else newRunId()
        var cursor: PageCursor? = if (resuming) previous!!.cursor?.let(::PageCursor) else null

        val visited = HashSet<PageCursor>()
        cursor?.let(visited::add)
        try {
            // Sources are foreign-keyed to the account, so the account row has to exist before the
            // first page is written or every commit fails the constraint.
            writer.ensureAccount(accountId, provider.id.value, provider.displayName)
            checkpoint(accountId, cursor, runId, STATE_RUNNING, null)
            while (true) {
                currentCoroutineContext().ensureActive()
                val page = when (val result = provider.tracks(page = PageRequest(cursor, pageSize))) {
                    is ProviderResult.Failure -> {
                        // Keep the cursor and run id: the next attempt continues from here.
                        checkpoint(accountId, cursor, runId, STATE_RUNNING, result.reason.toString())
                        _state.value = SyncState.Failed
                        return SyncOutcome.Failed(result.reason)
                    }
                    is ProviderResult.Success -> result.value
                }

                writer.upsertLibraryGraph(
                    artists = page.items.mapNotNull { it.artistEntity() }.distinctBy { it.id },
                    albums = page.items.mapNotNull { it.albumEntity() }.distinctBy { it.id },
                    recordings = page.items.map { it.recordingEntity() }.distinctBy { it.id },
                    sources = page.items.map { it.sourceEntity(accountId, runId) },
                )

                cursor = page.nextCursor
                if (cursor != null && !visited.add(cursor)) {
                    checkpoint(accountId, null, runId, "failed", "cursor-loop")
                    _state.value = SyncState.Failed
                    return SyncOutcome.Failed(ProviderFailure.MalformedData("nextCursor"))
                }
                checkpoint(accountId, cursor, runId, STATE_RUNNING, null)
                if (cursor == null) break
            }

            writer.markSourcesMissedByRunUnavailable(accountId, runId)
            val seen = writer.sourcesSeenInRun(accountId, runId)
            checkpoint(accountId, null, runId, "succeeded", null)
            _state.value = SyncState.Succeeded
            return SyncOutcome.Succeeded(seen, resumed = resuming)
        } catch (cancelled: CancellationException) {
            _state.value = SyncState.Cancelled
            // Stay "running" so the next call resumes; cancellation is not a failed scan.
            runCatching { checkpoint(accountId, cursor, runId, STATE_RUNNING, "cancelled") }
            throw cancelled
        } catch (local: Throwable) {
            // A storage failure must not leave the engine stuck reporting Running — that shows an
            // endless "updating your library" spinner and hides the real problem.
            _state.value = SyncState.Failed
            val message = local.message ?: local::class.simpleName.orEmpty()
            runCatching { checkpoint(accountId, cursor, runId, STATE_RUNNING, message) }
            return SyncOutcome.LocalFailure(message)
        } finally {
            lock.unlock()
        }
    }

    private suspend fun checkpoint(
        accountId: String,
        cursor: PageCursor?,
        runId: String,
        state: String,
        error: String?,
    ) {
        writer.writeCheckpoint(
            SyncCheckpointEntity(
                accountId = accountId,
                resource = RESOURCE,
                cursor = cursor?.value,
                runId = runId,
                state = state,
                updatedAtEpochMs = clock(),
                lastError = error,
            ),
        )
    }
}

internal fun Track.artistEntity(): ArtistEntity? =
    artist.id.value.takeIf { it.isNotBlank() }?.let { ArtistEntity(it, artist.name) }

internal fun Track.albumEntity(): AlbumEntity? =
    album?.let { AlbumEntity(it.id.value, it.title, it.artist.id.value.ifBlank { null }, it.year) }

internal fun Track.recordingEntity(): RecordingEntity {
    val mbid = recordingId.value.removePrefix("mbid:").takeIf { recordingId.value.startsWith("mbid:") }
    return RecordingEntity(
        id = recordingId.value,
        title = title,
        durationMs = durationMs,
        year = album?.year,
        language = null,
        musicBrainzRecordingId = mbid,
        isrc = null,
    )
}

internal fun Track.sourceEntity(accountId: String, runId: String? = null): TrackSourceEntity = TrackSourceEntity(
    accountId = accountId,
    remoteId = providerTrackId,
    recordingId = recordingId.value,
    albumId = album?.id?.value,
    artistId = artist.id.value.ifBlank { null },
    discNumber = null,
    trackNumber = null,
    codec = null,
    streamRevision = null,
    available = true,
    coverArtId = artworkId,
    lastSeenRunId = runId,
    addedAtEpochMs = addedAtEpochMs,
    mimeType = mimeType,
)
