package app.resona.core.player.download

import kotlin.test.Test
import kotlin.test.assertEquals

class TrackPrefetcherTest {

    private fun indices(current: Int, count: Int, ahead: Int = TrackPrefetcher.PREFETCH_AHEAD) =
        TrackPrefetcher.upcomingWindowIndices(current, count, ahead)

    @Test fun `returns the next few windows after the current one`() {
        assertEquals(listOf(1, 2, 3), indices(current = 0, count = 10))
        assertEquals(listOf(4, 5, 6), indices(current = 3, count = 10))
    }

    @Test fun `clamps to the end of the queue`() {
        assertEquals(listOf(8, 9), indices(current = 7, count = 10))
        assertEquals(emptyList(), indices(current = 9, count = 10))
    }

    @Test fun `empty for a degenerate queue or index`() {
        assertEquals(emptyList(), indices(current = 0, count = 0))
        assertEquals(emptyList(), indices(current = -1, count = 5))
        assertEquals(emptyList(), indices(current = 0, count = 1))
    }

    @Test fun `respects a custom look-ahead`() {
        assertEquals(listOf(1), indices(current = 0, count = 10, ahead = 1))
        assertEquals(listOf(1, 2, 3, 4, 5), indices(current = 0, count = 10, ahead = 5))
    }
}
