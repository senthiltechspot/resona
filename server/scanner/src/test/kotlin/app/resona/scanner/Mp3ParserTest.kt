package app.resona.scanner

import org.junit.Test
import java.io.ByteArrayInputStream
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class Mp3ParserTest {

    // --- builders -------------------------------------------------------------------------------

    private fun u32BE(v: Int): ByteArray = byteArrayOf(
        ((v ushr 24) and 0xFF).toByte(), ((v shr 16) and 0xFF).toByte(),
        ((v shr 8) and 0xFF).toByte(), (v and 0xFF).toByte(),
    )
    private fun syncsafe(v: Int): ByteArray =
        byteArrayOf(((v shr 21) and 0x7F).toByte(), ((v shr 14) and 0x7F).toByte(), ((v shr 7) and 0x7F).toByte(), (v and 0x7F).toByte())

    private fun id3v4Frame(id: String, text: String): ByteArray {
        val body = byteArrayOf(3) + text.toByteArray(Charsets.UTF_8) + byteArrayOf(0) // encoding=3 (UTF-8) + NUL
        return id.toByteArray(Charsets.ISO_8859_1) + syncsafe(body.size) + ByteArray(2) + body // + 2 flag bytes
    }

    private fun buildId3v2(vararg frames: ByteArray): ByteArray {
        val body = frames.flatMap { it.toList() }.toByteArray()
        return byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 4, 3, 0) + syncsafe(body.size) + body
    }

    // --- tests -----------------------------------------------------------------------------------

    @Test
    fun `parses id3v2 4 text frames`() {
        val id3 = buildId3v2(
            id3v4Frame("TIT2", "Song Title"),
            id3v4Frame("TPE1", "Artist Name"),
            id3v4Frame("TALB", "Album Name"),
            id3v4Frame("TRCK", "3"),
            id3v4Frame("TYER", "2020"),
        )
        val tags = Mp3Parser().parse(ByteArrayInputStream(id3), id3.size.toLong())
        assertNotNull(tags)
        assertEquals("Song Title", tags!!.title)
        assertEquals("Artist Name", tags.artist)
        assertEquals("Album Name", tags.album)
        assertEquals(3, tags.trackNumber)
        assertEquals(2020, tags.year)
    }

    @Test
    fun `parses id3v2 4 tpe2 album artist`() {
        val id3 = buildId3v2(id3v4Frame("TPE2", "Album Artist"))
        val tags = Mp3Parser().parse(ByteArrayInputStream(id3), id3.size.toLong())
        assertNotNull(tags)
        assertEquals("Album Artist", tags!!.albumArtist)
    }

    @Test
    fun `estimates duration in milliseconds from the first frame bitrate`() {
        // 10-byte ID3v2 header (empty) + MPEG-1 Layer III 128 kbps 44.1 kHz frame header.
        val id3Header = byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 4, 0, 0, 0, 0, 0, 0)
        val frame = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x00)
        // 16000 bytes of audio at 128 kbps = exactly 1000 ms (a 1000x bug used to yield 1e6 ms).
        val buf = id3Header + frame + ByteArray(16000 - frame.size)
        val tags = Mp3Parser().parse(ByteArrayInputStream(buf), buf.size.toLong())
        assertNotNull(tags)
        assertEquals(1000L, tags!!.durationMs)
    }
}
