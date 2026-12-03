package app.resona.core.sync

import app.resona.core.data.LibraryDao
import app.resona.core.data.OutboxEntity
import kotlin.random.Random
import kotlinx.coroutines.CancellationException

/** Outbox lifecycle from SEN-37: Pending → Sending → Applied | Retryable | NeedsUserAction. */
enum class OutboxState { Pending, Sending, Applied, Retryable, NeedsUserAction }

/** What a handler learned from trying to push one operation. */
sealed interface OutboxResult {
    data class Applied(val resultingRevision: String?) : OutboxResult
    /** Transient — retry with back-off; [retryAfterMs] honours a server Retry-After when present. */
    data class Retry(val retryAfterMs: Long?) : OutboxResult
    /** Auth, permission, or a write conflict — a human must act; never retried automatically. */
    data object NeedsUser : OutboxResult
    /** The operation can never succeed as written. */
    data object PermanentFailure : OutboxResult
}

fun interface OutboxHandler {
    suspend fun handle(entity: OutboxEntity): OutboxResult
}

interface OutboxStore {
    suspend fun ready(nowEpochMs: Long, limit: Int): List<OutboxEntity>
    suspend fun save(entity: OutboxEntity)
    /** Re-queue any row stuck in Sending because the process died mid-push. */
    suspend fun recoverStuck()
}

class DaoOutboxStore(private val dao: LibraryDao) : OutboxStore {
    override suspend fun ready(nowEpochMs: Long, limit: Int): List<OutboxEntity> =
        dao.readyOutbox(listOf(OutboxState.Pending.name, OutboxState.Retryable.name), nowEpochMs, limit)

    override suspend fun save(entity: OutboxEntity) = dao.upsertOutbox(entity)

    override suspend fun recoverStuck() = dao.requeueStuckOutbox()
}

data class OutboxRunSummary(val applied: Int, val retrying: Int, val needsUser: Int)

/**
 * Drains ready outbox rows through per-kind handlers. Retries use exponential back-off with full
 * jitter, capped at [maxAttempts]; a server Retry-After overrides the computed delay. Auth,
 * permission and conflict outcomes go straight to NeedsUserAction and are never retried, so there
 * is no infinite auth/403 loop. Non-idempotent writes must be expressed so the handler can
 * read-reconcile — the processor never blindly re-sends a Sending row it did not create.
 */
class OutboxProcessor(
    private val store: OutboxStore,
    private val handlers: Map<String, OutboxHandler>,
    private val clock: () -> Long = System::currentTimeMillis,
    private val random: Random = Random.Default,
    private val maxAttempts: Int = 8,
    private val baseBackoffMs: Long = 1_000,
) {
    /** Recover crash-orphaned rows, then drain. Call on app start / resume. */
    suspend fun recoverAndRun(limit: Int = 20): OutboxRunSummary {
        store.recoverStuck()
        return runOnce(limit)
    }

    suspend fun runOnce(limit: Int = 20): OutboxRunSummary {
        val now = clock()
        var applied = 0
        var retrying = 0
        var needsUser = 0
        for (row in store.ready(now, limit)) {
            val handler = handlers[row.kind]
            if (handler == null) {
                store.save(row.copy(state = OutboxState.NeedsUserAction.name, lastError = "no handler for ${row.kind}"))
                needsUser++
                continue
            }
            store.save(row.copy(state = OutboxState.Sending.name))
            val result = try {
                handler.handle(row)
            } catch (cancelled: CancellationException) {
                store.save(row.copy(state = OutboxState.Pending.name))
                throw cancelled
            } catch (t: Throwable) {
                OutboxResult.Retry(null)
            }
            when (result) {
                is OutboxResult.Applied -> {
                    store.save(
                        row.copy(
                            state = OutboxState.Applied.name,
                            resultingRemoteRevision = result.resultingRevision,
                            lastError = null,
                        ),
                    )
                    applied++
                }
                is OutboxResult.Retry -> {
                    val attempt = row.attemptCount + 1
                    if (attempt >= maxAttempts) {
                        store.save(
                            row.copy(
                                state = OutboxState.NeedsUserAction.name,
                                attemptCount = attempt,
                                lastError = "gave up after $attempt attempts",
                            ),
                        )
                        needsUser++
                    } else {
                        val delay = result.retryAfterMs ?: jitteredBackoff(attempt)
                        store.save(
                            row.copy(
                                state = OutboxState.Retryable.name,
                                attemptCount = attempt,
                                nextAttemptAtEpochMs = now + delay,
                                lastError = "retry $attempt scheduled",
                            ),
                        )
                        retrying++
                    }
                }
                OutboxResult.NeedsUser, OutboxResult.PermanentFailure -> {
                    store.save(row.copy(state = OutboxState.NeedsUserAction.name, lastError = result.toString()))
                    needsUser++
                }
            }
        }
        return OutboxRunSummary(applied, retrying, needsUser)
    }

    private fun jitteredBackoff(attempt: Int): Long {
        val exp = baseBackoffMs shl (attempt - 1).coerceIn(0, 10)
        return random.nextLong(0, exp.coerceAtLeast(1L))
    }
}
