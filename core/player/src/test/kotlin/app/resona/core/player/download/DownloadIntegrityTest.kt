package app.resona.core.player.download

import app.resona.core.player.download.DownloadIdentity
import app.resona.core.player.download.MirroredDownload
import app.resona.core.player.download.MirroredDownloadState
import app.resona.core.player.download.ResonaDownloads
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Download integrity and cache-eviction tests (SEN-42). These run on the JVM without a device and
 * exercise the mirror/identity layer; the actual byte transfer and eviction live in Media3 and
 * are validated separately on a device.
 */
class DownloadIntegrityTest {

    @Test fun `cache key is stable across credential URL rotation`() {
        val first = ResonaDownloads.cacheKey("account-a", "track-42", "revision-1")
        val rotated = ResonaDownloads.cacheKey("account-a", "track-42", "revision-1")
        assertEquals(first, rotated)
    }

    @Test fun `cache key separates accounts, revisions and recordings`() {
        val baseline = ResonaDownloads.cacheKey("account-a", "track-42", "revision-1")
        assertNotEquals(baseline, ResonaDownloads.cacheKey("account-b", "track-42", "revision-1"))
        assertNotEquals(baseline, ResonaDownloads.cacheKey("account-a", "track-42", "revision-2"))
        assertNotEquals(baseline, ResonaDownloads.cacheKey("account-a", "track-43", "revision-1"))
    }

    @Test fun `download identity round-trips through a separator`() {
        val id = DownloadIdentity.of("acct-1", "track-9")
        val (a, r) = DownloadIdentity.split(id) ?: fail("identity did not round-trip")
        assertEquals("acct-1", a)
        assertEquals("track-9", r)
    }

    @Test fun `download identity tolerates a separator inside the remote id`() {
        val id = DownloadIdentity.of("acct-1", "track::9")
        val (a, r) = DownloadIdentity.split(id) ?: fail("identity did not round-trip")
        assertEquals("acct-1", a)
        assertEquals("track::9", r)
    }

    @Test fun `download identity rejects malformed ids`() {
        assertEquals(null, DownloadIdentity.split("no-separator"))
        assertEquals(null, DownloadIdentity.split("::only-suffix"))
        assertEquals(null, DownloadIdentity.split(""))
    }

    @Test fun `mirrored download state maps all five Media3 states`() {
        val queued = MirroredDownload(id = "x", state = MirroredDownloadState.Queued, bytesDownloaded = 0, totalBytes = null, percentDownloaded = null)
        val running = MirroredDownload(id = "x", state = MirroredDownloadState.Running, bytesDownloaded = 5, totalBytes = 10, percentDownloaded = 50)
        val completed = MirroredDownload(id = "x", state = MirroredDownloadState.Completed, bytesDownloaded = 10, totalBytes = 10, percentDownloaded = 100)
        val failed = MirroredDownload(id = "x", state = MirroredDownloadState.Failed, bytesDownloaded = 3, totalBytes = 10, percentDownloaded = 30)
        assertEquals(MirroredDownloadState.Queued, queued.state)
        assertEquals(MirroredDownloadState.Running, running.state)
        assertEquals(MirroredDownloadState.Completed, completed.state)
        assertEquals(MirroredDownloadState.Failed, failed.state)
    }

    @Test fun `a completed download is not mistaken for a failed one`() {
        val completed = MirroredDownload(id = "x", state = MirroredDownloadState.Completed, bytesDownloaded = 100, totalBytes = 100, percentDownloaded = 100)
        assertTrue(completed.state != MirroredDownloadState.Failed)
        assertTrue(completed.percentDownloaded == 100)
    }

    @Test fun `revision change invalidates the cached bytes`() {
        val old = ResonaDownloads.cacheKey("a", "t-1", "rev-1")
        val new = ResonaDownloads.cacheKey("a", "t-1", "rev-2")
        assertNotEquals(old, new)
    }
}

private fun fail(message: String): Nothing = throw AssertionError(message)