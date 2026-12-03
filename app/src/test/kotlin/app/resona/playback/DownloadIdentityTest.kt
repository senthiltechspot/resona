package app.resona.playback

import app.resona.core.player.download.DownloadIdentity
import app.resona.core.player.download.ResonaDownloads
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

/**
 * SEN-71 acceptance: a rotating credential-bearing URL must keep pointing at the same cached bytes,
 * while a different revision or encoding must never collide with them.
 */
class DownloadIdentityTest {
    @Test fun `identity round-trips through the download index id`() {
        val id = DownloadIdentity.of("account-1", "song-42")
        assertEquals("account-1" to "song-42", DownloadIdentity.split(id))
    }

    @Test fun `a remote id containing the separator still round-trips`() {
        val id = DownloadIdentity.of("account-1", "weird::id")
        assertEquals("account-1" to "weird::id", DownloadIdentity.split(id))
    }

    @Test fun `malformed ids split to null instead of a wrong pair`() {
        assertNull(DownloadIdentity.split("no-separator"))
        assertNull(DownloadIdentity.split("::leading"))
        assertNull(DownloadIdentity.split("trailing::"))
    }

    @Test fun `the cache key ignores URL rotation but separates revisions`() {
        val first = ResonaDownloads.cacheKey("account-1", "song-42", "rev-1")
        val second = ResonaDownloads.cacheKey("account-1", "song-42", "rev-1")
        assertEquals(first, second, "the same track at the same revision must reuse its cached bytes")

        assertNotEquals(first, ResonaDownloads.cacheKey("account-1", "song-42", "rev-2"))
        assertNotEquals(first, ResonaDownloads.cacheKey("account-2", "song-42", "rev-1"))
        assertNotEquals(first, ResonaDownloads.cacheKey("account-1", "song-43", "rev-1"))
    }

    @Test fun `a missing revision is still a distinct key from any revision`() {
        assertNotEquals(
            ResonaDownloads.cacheKey("account-1", "song-42", null),
            ResonaDownloads.cacheKey("account-1", "song-42", "rev-1"),
        )
    }
}
