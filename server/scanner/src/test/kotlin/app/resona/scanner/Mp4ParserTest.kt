package app.resona.scanner

import org.junit.Test
import java.io.ByteArrayInputStream
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class Mp4ParserTest {

    private fun u32BE(v: Int): ByteArray = byteArrayOf(
        ((v ushr 24) and 0xFF).toByte(), ((v shr 16) and 0xFF).toByte(),
        ((v shr 8) and 0xFF).toByte(), (v and 0xFF).toByte(),
    )

    private fun box(type: String, body: ByteArray): ByteArray =
        u32BE(8 + body.size) + type.toByteArray(Charsets.ISO_8859_1) + body

    /** `data` child inside a text atom (e.g. `©nam`): [size][type][flags(4)][lang(2)][string+NUL]. */
    private fun textDataAtom(text: String): ByteArray {
        val body = ByteArray(6) + text.toByteArray(Charsets.UTF_8) + byteArrayOf(0)
        return box("data", body)
    }

    private fun textAtom(type: String, text: String): ByteArray = box(type, textDataAtom(text))

    private fun mvhdBox(timescale: Int, durationMs: Long): ByteArray = box(
        "mvhd",
        byteArrayOf(0) + ByteArray(3) + ByteArray(4) + ByteArray(4) + u32BE(timescale) + u32BE((durationMs * timescale / 1000).toInt()),
    )

    @Test
    fun `parses mvhd duration`() {
        val file = box("ftyp", ByteArray(0)) + mvhdBox(timescale = 1000, durationMs = 5000)
        val tags = Mp4Parser().parse(ByteArrayInputStream(file), file.size.toLong())
        assertNotNull(tags)
        assertEquals(5000L, tags!!.durationMs)
    }

    @Test
    fun `parses ilst text atoms`() {
        val ilst = box(
            "ilst",
            textAtom("©nam", "My Song") + textAtom("©ART", "Artist Name") + textAtom("aART", "Album Artist") +
                textAtom("©alb", "My Album") + textAtom("©day", "2021"),
        )
        val moov = box("moov", box("udta", box("meta", ByteArray(4) + ilst)))
        val file = box("ftyp", ByteArray(0)) + moov
        val tags = Mp4Parser().parse(ByteArrayInputStream(file), file.size.toLong())
        assertNotNull(tags)
        assertEquals("My Song", tags!!.title)
        assertEquals("Artist Name", tags.artist)
        assertEquals("Album Artist", tags.albumArtist)
        assertEquals("My Album", tags.album)
        assertEquals(2021, tags.year)
    }

    @Test
    fun `finds moov after a large mdat when reading a file`() {
        val ilst = box("ilst", textAtom("©nam", "Live at the Pier") + textAtom("©ART", "Aurora Lane"))
        val moov = box("moov", mvhdBox(timescale = 1000, durationMs = 40_000) + box("udta", box("meta", ByteArray(4) + ilst)))
        // Media data bigger than the 6 MB the stream parser reads, with moov written after it.
        val mdat = box("mdat", ByteArray(ReadAll.MAX_READ + 1024))
        val bytes = box("ftyp", "isom".toByteArray()) + mdat + moov
        val file = java.io.File.createTempFile("late-moov", ".mp4")
        try {
            file.writeBytes(bytes)
            assertNull(Mp4Parser().parse(ByteArrayInputStream(bytes), bytes.size.toLong())!!.title, "the head-only reader misses it")
            val tags = Mp4Parser().parseFile(file)
            assertNotNull(tags)
            assertEquals("Live at the Pier", tags!!.title)
            assertEquals("Aurora Lane", tags.artist)
            assertEquals(40_000L, tags.durationMs)
        } finally {
            file.delete()
        }
    }

    @Test
    fun `non-mp4 returns null`() {
        assertNull(Mp4Parser().parse(ByteArrayInputStream(ByteArray(64)), 64L))
    }
}
