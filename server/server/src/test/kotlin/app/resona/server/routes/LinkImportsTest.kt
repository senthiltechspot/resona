package app.resona.server.routes

import app.resona.server.tools.ToolManager
import java.net.URI
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LinkImportsTest {

    @Test
    fun `links are sorted into direct files, sites and magnets`() {
        assertEquals(LinkImports.Source.DIRECT, LinkImports.classify("https://example.com/music/song.FLAC?dl=1").getOrThrow())
        assertEquals(LinkImports.Source.SITE, LinkImports.classify("https://www.dailymotion.com/video/x8abcd").getOrThrow())
        assertEquals(LinkImports.Source.SITE, LinkImports.classify("https://youtu.be/dQw4w9WgXcQ").getOrThrow())
        assertEquals(LinkImports.Source.MAGNET, LinkImports.classify("magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567&dn=Album").getOrThrow())
    }

    @Test
    fun `unsafe or broken links are refused`() {
        for (bad in listOf("", "--exec=id", "file:///etc/passwd", "ftp://example.com/a.mp3", "http://127.0.0.1:8169/a.mp3",
            "http://10.0.0.5/a.mp3", "http://192.168.1.2/", "http://[::1]/a.mp3", "http://100.86.65.82/a.mp3", "magnet:?dn=nohash")) {
            assertTrue(LinkImports.classify(bad).isFailure, "should refuse $bad")
        }
    }

    @Test
    fun `file names come from the header or the path and must be media`() {
        val uri = URI("https://example.com/files/My%20Song.mp3")
        assertEquals("My Song.mp3", LinkImports.fileName(null, uri, "audio/mpeg"))
        assertEquals("Live set.flac", LinkImports.fileName("attachment; filename=\"Live set.flac\"", uri, ""))
        assertEquals("_.._etc_passwd.mp3", LinkImports.fileName("attachment; filename=\"/../etc/passwd\"", URI("https://e.com/x"), "audio/mpeg"))
        assertEquals("stream.mp4", LinkImports.fileName(null, URI("https://e.com/stream"), "video/mp4"))
        assertNull(LinkImports.fileName(null, URI("https://e.com/page.html"), "text/html"))
    }

    @Test
    fun `magnet names are read from dn`() {
        assertEquals("Some Album (2024)", LinkImports.magnetName("magnet:?xt=urn:btih:abc&dn=Some+Album+%282024%29&tr=udp://x"))
        assertNull(LinkImports.magnetName("magnet:?xt=urn:btih:abc"))
    }

    @Test
    fun `tool downloads must match the published checksum`() {
        val bytes = "binary".toByteArray()
        val sum = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        ToolManager.verify(bytes, "deadbeef  other\n$sum  yt-dlp_linux\n", "yt-dlp_linux")
        ToolManager.verify(bytes, "$sum *yt-dlp.exe", "yt-dlp.exe")
        assertFailsWith<IllegalStateException> { ToolManager.verify("tampered".toByteArray(), "$sum  yt-dlp_linux", "yt-dlp_linux") }
        assertFailsWith<IllegalStateException> { ToolManager.verify(bytes, "$sum  something-else", "yt-dlp_linux") }
    }
}
