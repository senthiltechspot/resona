package app.resona.playback

import app.resona.core.data.LibraryDao
import app.resona.core.data.OutboxEntity
import app.resona.core.provider.PlaylistProvider
import app.resona.core.provider.ProviderFailure
import app.resona.core.provider.ProviderResult
import app.resona.core.sync.OutboxHandler
import app.resona.core.sync.OutboxProcessor
import app.resona.core.sync.OutboxResult
import java.util.UUID

/**
 * One failure taxonomy for every playlist write.
 *
 * Auth, permission and 409-conflict outcomes are never retried — a retry loop cannot fix them and
 * would burn the attempt budget before a human ever sees the problem (SEN-37).
 */
internal fun ProviderFailure.toOutboxResult(): OutboxResult = when (this) {
    ProviderFailure.AuthenticationRequired, ProviderFailure.Forbidden -> OutboxResult.NeedsUser
    is ProviderFailure.RateLimited -> OutboxResult.Retry(retryAfterMs)
    ProviderFailure.Unavailable, ProviderFailure.Cancelled -> OutboxResult.Retry(null)
    is ProviderFailure.Transport -> OutboxResult.Retry(null)
    is ProviderFailure.Remote -> if (code == 409) OutboxResult.NeedsUser else OutboxResult.PermanentFailure
    else -> OutboxResult.PermanentFailure
}

/** Operation kinds, also the keys the processor dispatches on. */
object PlaylistOps {
    const val REPLACE = "playlist_replace"
    const val CREATE = "playlist_create"
    const val RENAME = "playlist_rename"
    const val DELETE = "playlist_delete"
}

/** Payload: first line = playlist id, second line = comma-joined remote track ids. */
class PlaylistReplaceHandler(private val provider: () -> PlaylistProvider?) : OutboxHandler {
    override suspend fun handle(entity: OutboxEntity): OutboxResult {
        val p = provider() ?: return OutboxResult.NeedsUser
        val playlistId = entity.payload.substringBefore('\n')
        val ids = entity.payload.substringAfter('\n', "")
            .split(',').map { it.trim() }.filter { it.isNotEmpty() }
        return when (val r = p.replacePlaylistEntries(playlistId, entity.expectedRemoteRevision, ids)) {
            is ProviderResult.Success -> OutboxResult.Applied(r.value.revision)
            is ProviderResult.Failure -> r.reason.toOutboxResult()
        }
    }
}

/** Payload: the playlist name. */
class PlaylistCreateHandler(private val provider: () -> PlaylistProvider?) : OutboxHandler {
    override suspend fun handle(entity: OutboxEntity): OutboxResult {
        val p = provider() ?: return OutboxResult.NeedsUser
        return when (val r = p.createPlaylist(entity.payload.trim())) {
            is ProviderResult.Success -> OutboxResult.Applied(r.value.revision)
            is ProviderResult.Failure -> r.reason.toOutboxResult()
        }
    }
}

/** Payload: first line = playlist id, second line = new name. */
class PlaylistRenameHandler(private val provider: () -> PlaylistProvider?) : OutboxHandler {
    override suspend fun handle(entity: OutboxEntity): OutboxResult {
        val p = provider() ?: return OutboxResult.NeedsUser
        val playlistId = entity.payload.substringBefore('\n')
        val name = entity.payload.substringAfter('\n', "").trim()
        if (playlistId.isBlank() || name.isEmpty()) return OutboxResult.PermanentFailure
        return when (val r = p.renamePlaylist(playlistId, name)) {
            is ProviderResult.Success -> OutboxResult.Applied(r.value.revision)
            is ProviderResult.Failure -> r.reason.toOutboxResult()
        }
    }
}

/** Payload: the playlist id. A playlist already gone from the server counts as applied. */
class PlaylistDeleteHandler(private val provider: () -> PlaylistProvider?) : OutboxHandler {
    override suspend fun handle(entity: OutboxEntity): OutboxResult {
        val p = provider() ?: return OutboxResult.NeedsUser
        return when (val r = p.deletePlaylist(entity.payload.trim())) {
            is ProviderResult.Success -> OutboxResult.Applied(null)
            is ProviderResult.Failure ->
                if (r.reason == ProviderFailure.NotFound) OutboxResult.Applied(null)
                else r.reason.toOutboxResult()
        }
    }
}

/** Every playlist handler, keyed by operation kind. */
fun playlistHandlers(provider: () -> PlaylistProvider?): Map<String, OutboxHandler> = mapOf(
    PlaylistOps.REPLACE to PlaylistReplaceHandler(provider),
    PlaylistOps.CREATE to PlaylistCreateHandler(provider),
    PlaylistOps.RENAME to PlaylistRenameHandler(provider),
    PlaylistOps.DELETE to PlaylistDeleteHandler(provider),
)

/**
 * Moves the entry at [from] to [to], clamping [to] into range. Returns null when the move would
 * change nothing, so a stray drag never costs a server round-trip.
 */
internal fun reorder(ids: List<String>, from: Int, to: Int): List<String>? {
    if (from !in ids.indices) return null
    val target = to.coerceIn(0, ids.lastIndex)
    if (target == from) return null
    return ids.toMutableList().apply { add(target, removeAt(from)) }
}

/**
 * Removes playlist entries by position, preserving other occurrences of the same track id.
 * A playlist may legally contain a track more than once, so removal by remote track id would
 * silently remove entries the user did not select.
 */
internal fun <T> removeIndices(entries: List<T>, indexes: Set<Int>): List<T> =
    entries.filterIndexed { index, _ -> index !in indexes }

/**
 * A bounded undo stack for playlist edits (SEN-74). Each committed edit pushes the previous
 * state; [undo] replays it as a fresh outbox operation, so an undo is itself outbox-backed and
 * survives process death. The stack is capped so a session cannot grow without bound.
 */
class PlaylistUndoStack(
    private val editor: PlaylistEditor,
    private val maxDepth: Int = 50,
) {
    private data class Entry(val playlistId: String, val expectedRevision: String?, val ids: List<String>)

    private val entries = ArrayDeque<Entry>()

    /** Remember the state that [ids] replaced, so it can be restored. */
    fun snapshot(playlistId: String, expectedRevision: String?, ids: List<String>) {
        if (ids.isEmpty()) return
        entries.addFirst(Entry(playlistId, expectedRevision, ids.toList()))
        while (entries.size > maxDepth) entries.removeLast()
    }

    /** True when there is an edit to undo. */
    val canUndo: Boolean get() = entries.isNotEmpty()

    /** Pop the most recent snapshot and re-apply it as a whole-list replace. */
    suspend fun undo(): Boolean {
        val entry = entries.removeFirstOrNull() ?: return false
        editor.replace(entry.playlistId, entry.expectedRevision, entry.ids)
        return true
    }

    fun clear() = entries.clear()
}

/**
 * Enqueues a playlist edit as one outbox operation, then nudges the processor. Every edit goes
 * through the outbox — never straight to the network — so an edit made offline is kept and applied
 * later rather than lost or silently dropped.
 */
class PlaylistEditor(
    private val dao: LibraryDao,
    private val processor: OutboxProcessor,
    private val accountId: String,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** Recover crash-orphaned operations and drain the queue. Call on app start. */
    suspend fun recoverAndRun() = processor.recoverAndRun()

    suspend fun replace(playlistId: String, expectedRevision: String?, remoteTrackIds: List<String>) =
        enqueue(PlaylistOps.REPLACE, "playlist:$playlistId", playlistId + "\n" + remoteTrackIds.joinToString(","), expectedRevision)

    /** Add to the end. Callers pass the current list so the write stays a whole-list replace. */
    suspend fun addTrack(playlistId: String, expectedRevision: String?, currentIds: List<String>, remoteTrackId: String) =
        replace(playlistId, expectedRevision, currentIds + remoteTrackId)

    /** Move one entry. Out-of-range targets are clamped and no-ops write nothing. */
    suspend fun move(playlistId: String, expectedRevision: String?, currentIds: List<String>, from: Int, to: Int) {
        val reordered = reorder(currentIds, from, to) ?: return
        replace(playlistId, expectedRevision, reordered)
    }

    suspend fun create(name: String) = enqueue(PlaylistOps.CREATE, "playlist-create:$name", name, null)

    suspend fun rename(playlistId: String, expectedRevision: String?, name: String) =
        enqueue(PlaylistOps.RENAME, "playlist-rename:$playlistId", playlistId + "\n" + name, expectedRevision)

    suspend fun delete(playlistId: String, expectedRevision: String?) =
        enqueue(PlaylistOps.DELETE, "playlist-delete:$playlistId", playlistId, expectedRevision)

    private suspend fun enqueue(kind: String, idPrefix: String, payload: String, expectedRevision: String?) {
        val now = clock()
        dao.upsertOutbox(
            OutboxEntity(
                id = UUID.randomUUID().toString(),
                operationId = "$idPrefix:$now",
                accountId = accountId,
                kind = kind,
                payload = payload,
                expectedRemoteRevision = expectedRevision,
                resultingRemoteRevision = null,
                state = "Pending",
                attemptCount = 0,
                nextAttemptAtEpochMs = null,
                lastError = null,
            ),
        )
        processor.runOnce()
    }
}
