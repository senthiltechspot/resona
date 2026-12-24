package app.resona.update

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReleasesTest {
    private val sha = "ab".repeat(32)
    private fun release(
        url: String = "https://github.com/senthiltechspot/resona/releases/download/v0.2.13/resona-android-0.2.13.apk",
        digest: String? = "\"sha256:$sha\"",
        extra: String = "",
    ) = """{"tag_name":"v0.2.13",$extra"html_url":"https://github.com/senthiltechspot/resona/releases/tag/v0.2.13","assets":[
        {"name":"resona-server-0.2.13.zip","browser_download_url":"https://github.com/senthiltechspot/resona/x.zip","size":5,"digest":"sha256:$sha"},
        {"name":"resona-android-0.2.13.apk","browser_download_url":"$url","size":6488446,"digest":$digest}]}"""

    @Test fun `reads the Android file and its checksum`() {
        val r = assertNotNull(Releases.parse(release()))
        assertEquals("0.2.13", r.version)
        assertEquals(6_488_446, r.sizeBytes)
        assertEquals(sha, r.sha256)
    }

    @Test fun `refuses files without a checksum or from anywhere else`() {
        assertNull(Releases.parse(release(digest = null)))
        assertNull(Releases.parse(release(url = "http://github.com/senthiltechspot/resona/a.apk")))
        assertNull(Releases.parse(release(url = "https://evil.example/senthiltechspot/resona/a.apk")))
        assertNull(Releases.parse(release(url = "https://github.com@evil.example/senthiltechspot/resona/a.apk")))
        assertNull(Releases.parse(release(url = "https://github.com/someone/else/a.apk")))
        assertNull(Releases.parse(release(extra = "\"prerelease\":true,")))
        assertNull(Releases.parse("not json"))
    }

    @Test fun `compares versions by number`() {
        assertTrue(Releases.isNewer("0.2.13", "0.2.12"))
        assertTrue(Releases.isNewer("0.2.13", "0.2.9"))
        assertTrue(Releases.isNewer("0.3", "0.2.99"))
        assertFalse(Releases.isNewer("0.2.12", "0.2.12"))
        assertFalse(Releases.isNewer("0.2.9", "0.2.12"))
        assertFalse(Releases.isNewer("latest", "0.2.12"))
    }
}
