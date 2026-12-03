package app.resona.core.sync

import app.resona.core.data.OutboxEntity
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.test.runTest

private class FakeOutboxStore : OutboxStore {
    val rows = linkedMapOf<String, OutboxEntity>()
    override suspend fun ready(nowEpochMs: Long, limit: Int): List<OutboxEntity> =
        rows.values.filter {
            (it.state == OutboxState.Pending.name || it.state == OutboxState.Retryable.name) &&
                (it.nextAttemptAtEpochMs == null || it.nextAttemptAtEpochMs!! <= nowEpochMs)
        }.take(limit)
    override suspend fun save(entity: OutboxEntity) { rows[entity.id] = entity }
    override suspend fun recoverStuck() {
        rows.values.filter { it.state == OutboxState.Sending.name }.forEach {
            rows[it.id] = it.copy(state = OutboxState.Pending.name)
        }
    }
}

private fun pending(id: String, kind: String = "playlist_replace") = OutboxEntity(
    id = id, operationId = "op-$id", accountId = "acc", kind = kind, payload = "{}",
    expectedRemoteRevision = "r1", resultingRemoteRevision = null,
    state = OutboxState.Pending.name, attemptCount = 0, nextAttemptAtEpochMs = null, lastError = null,
)

class OutboxProcessorTest {
    @Test
    fun `applied operation records the resulting revision`() = runTest {
        val store = FakeOutboxStore().apply { rows[pending("1").id] = pending("1") }
        val processor = OutboxProcessor(
            store,
            mapOf("playlist_replace" to OutboxHandler { OutboxResult.Applied("r2") }),
            clock = { 100L },
        )
        val summary = processor.runOnce()
        assertEquals(OutboxRunSummary(applied = 1, retrying = 0, needsUser = 0), summary)
        assertEquals(OutboxState.Applied.name, store.rows["1"]!!.state)
        assertEquals("r2", store.rows["1"]!!.resultingRemoteRevision)
    }

    @Test
    fun `auth failure goes straight to NeedsUserAction and is not retried`() = runTest {
        val store = FakeOutboxStore().apply { rows["1"] = pending("1") }
        var calls = 0
        val processor = OutboxProcessor(
            store,
            mapOf("playlist_replace" to OutboxHandler { calls++; OutboxResult.NeedsUser }),
            clock = { 100L },
        )
        processor.runOnce()
        processor.runOnce()
        assertEquals(1, calls) // never picked up again
        assertEquals(OutboxState.NeedsUserAction.name, store.rows["1"]!!.state)
    }

    @Test
    fun `transient failure schedules a jittered retry, honours Retry-After, and caps attempts`() = runTest {
        val store = FakeOutboxStore().apply { rows["1"] = pending("1") }
        val processor = OutboxProcessor(
            store,
            mapOf("playlist_replace" to OutboxHandler { OutboxResult.Retry(5_000) }),
            clock = { 1_000L },
            random = Random(0),
            maxAttempts = 3,
        )
        processor.runOnce()
        assertEquals(OutboxState.Retryable.name, store.rows["1"]!!.state)
        assertEquals(6_000L, store.rows["1"]!!.nextAttemptAtEpochMs) // now + Retry-After
        assertEquals(1, store.rows["1"]!!.attemptCount)

        // Force it ready again and exhaust attempts.
        store.rows["1"] = store.rows["1"]!!.copy(nextAttemptAtEpochMs = 0)
        processor.runOnce()
        store.rows["1"] = store.rows["1"]!!.copy(nextAttemptAtEpochMs = 0)
        processor.runOnce()
        assertEquals(OutboxState.NeedsUserAction.name, store.rows["1"]!!.state)
    }

    @Test
    fun `recoverAndRun re-queues a row orphaned in Sending`() = runTest {
        val store = FakeOutboxStore().apply {
            rows["1"] = pending("1").copy(state = OutboxState.Sending.name)
        }
        val processor = OutboxProcessor(
            store,
            mapOf("playlist_replace" to OutboxHandler { OutboxResult.Applied("r2") }),
            clock = { 1L },
        )
        val summary = processor.recoverAndRun()
        assertEquals(1, summary.applied)
        assertEquals(OutboxState.Applied.name, store.rows["1"]!!.state)
    }

    @Test
    fun `an unknown kind needs user attention`() = runTest {
        val store = FakeOutboxStore().apply { rows["1"] = pending("1", kind = "mystery") }
        val processor = OutboxProcessor(store, emptyMap(), clock = { 1L })
        val summary = processor.runOnce()
        assertEquals(1, summary.needsUser)
        assertEquals(OutboxState.NeedsUserAction.name, store.rows["1"]!!.state)
    }
}
