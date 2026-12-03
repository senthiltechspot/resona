package app.resona.core.player.download

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class CacheRetentionPolicyTest {
    @Test
    fun `evicts oldest disposable entries first`() {
        val entries = listOf(
            CacheCandidate("new", 40, 30, CacheRetentionReason.PLAYBACK_CACHE),
            CacheCandidate("old", 40, 10, CacheRetentionReason.PLAYBACK_CACHE),
            CacheCandidate("kept", 90, 1, CacheRetentionReason.EXPLICIT_DOWNLOAD),
        )
        assertEquals(listOf("old"), CacheRetentionPolicy.evictionCandidates(entries, 130).map { it.cacheKey })
    }

    @Test
    fun `never evicts explicit or managed offline content`() {
        val entries = listOf(
            CacheCandidate("download", 200, 1, CacheRetentionReason.EXPLICIT_DOWNLOAD),
            CacheCandidate("managed", 200, 2, CacheRetentionReason.MANAGED_OFFLINE),
        )
        assertEquals(emptyList(), CacheRetentionPolicy.evictionCandidates(entries, 0))
    }

    @Test
    fun `rejects negative capacity`() {
        assertFailsWith<IllegalArgumentException> {
            CacheRetentionPolicy.evictionCandidates(emptyList(), -1)
        }
    }
}
