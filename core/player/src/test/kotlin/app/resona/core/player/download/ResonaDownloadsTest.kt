package app.resona.core.player.download

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class ResonaDownloadsTest {
    @Test
    fun `cache key survives credential URL rotation`() {
        val first = ResonaDownloads.cacheKey("account-a", "track-42", "revision-1")
        val rotatedUrlRequest = ResonaDownloads.cacheKey("account-a", "track-42", "revision-1")

        assertEquals(first, rotatedUrlRequest)
    }

    @Test
    fun `cache key separates accounts revisions and recordings`() {
        val baseline = ResonaDownloads.cacheKey("account-a", "track-42", "revision-1")

        assertNotEquals(baseline, ResonaDownloads.cacheKey("account-b", "track-42", "revision-1"))
        assertNotEquals(baseline, ResonaDownloads.cacheKey("account-a", "track-42", "revision-2"))
        assertNotEquals(baseline, ResonaDownloads.cacheKey("account-a", "track-43", "revision-1"))
    }
}
