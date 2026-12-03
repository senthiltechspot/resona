package app.resona.core.sync

import app.resona.core.provider.PageCursor
import app.resona.core.provider.PageRequest
import app.resona.core.provider.ProviderResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * Release test matrix (SEN-43 / PERF-6). Each fixture size is exercised here so the matrix is
 * reproducible on CI without a device. Device-only measurements (battery, jank, cold launch)
 * remain a separate gate recorded in `docs/performance-budgets.md`.
 */
class ReleaseMatrixTest {

    @Test fun `fixture sizes are deterministic`() {
        val first = LibraryFixtures.page(5, 0)
        val second = LibraryFixtures.page(5, 0)
        assertEquals(first.map { it.id.value }, second.map { it.id.value })
    }

    @Test fun `100k fixture is lazy - only the requested page is materialised`() = runBlocking {
        val provider = FixtureProvider(totalTracks = 100_000)
        val result = provider.tracks(null, PageRequest(PageCursor("0")))
        val page = (result as ProviderResult.Success).value
        assertEquals(200, page.items.size)
        assertTrue(page.items.all { it.id.value.startsWith("fixture-t-") })
    }

    @Test fun `page cursor advances correctly across the library`() = runBlocking {
        val provider = FixtureProvider(totalTracks = 1000, pageSize = 200)
        var cursor: PageCursor? = PageCursor("0")
        var total = 0
        var iterations = 0
        while (cursor != null && iterations < 20) {
            val result = provider.tracks(null, PageRequest(cursor))
            val page = (result as ProviderResult.Success).value
            total += page.items.size
            cursor = page.nextCursor
            iterations++
        }
        assertEquals(1000, total)
    }

    @Test fun `empty library produces an empty page`() = runBlocking {
        val provider = FixtureProvider(totalTracks = 0)
        val result = provider.tracks(null, PageRequest(PageCursor("0")))
        val page = (result as ProviderResult.Success).value
        assertTrue(page.items.isEmpty())
        assertEquals(null, page.nextCursor)
    }
}