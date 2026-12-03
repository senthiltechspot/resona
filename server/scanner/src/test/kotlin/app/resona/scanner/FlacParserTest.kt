package app.resona.scanner

import org.junit.Test
import java.io.ByteArrayInputStream
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class FlacParserTest {

    private fun u32LE(v: Int): ByteArray = byteArrayOf(
        (v and 0xFF).toByte(), ((v shr 8) and 0xFF).toByte(),
        ((v shr 16) and 0xFF).toByte(), ((v shr 24) and 0xFF).toByte(),
    )
    private fun u64LE(v: Long): ByteArray {
        val out = ByteArray(8)
        for (i in 0 until 8) out[i] = ((v ushr (i * 8)) and 0xFF).toByte()
        return out
    }

    private fun block(type: Int, data: ByteArray): ByteArray =
        byteArrayOf(type.toByte(), 0, 0, data.size.toByte()) + data

    private fun textKv(key: String, value: String): ByteArray =
        u32LE(key.length + 1 + value.length) + (key + "=" + value).toByteArray(Charsets.ISO_8859_1)

    @Test
    fun `parses stream info duration`() {
        val rate = 44100L
        val totalSamples = 441000L
        val packed = (rate shl 44) or totalSamples
        val streamInfo = ByteArray(34)
        u64LE(packed).copyInto(streamInfo, 0)
        val file = "fLaC".toByteArray(Charsets.ISO_8859_1) + block(0, streamInfo)
        val tags = FlacParser().parse(ByteArrayInputStream(file), file.size.toLong())
        assertNotNull(tags)
        assertEquals(10000L, tags!!.durationMs)
    }

    @Test
    fun `parses vorbis comment title`() {
        val vendor = "libflac"
        val commentData = u32LE(vendor.length) + vendor.toByteArray(Charsets.ISO_8859_1) + u32LE(1) + textKv("TITLE", "My Song")
        val file = "fLaC".toByteArray(Charsets.ISO_8859_1) + block(4, commentData)
        val tags = FlacParser().parse(ByteArrayInputStream(file), file.size.toLong())
        assertNotNull(tags)
        assertEquals("My Song", tags!!.title)
    }
}
