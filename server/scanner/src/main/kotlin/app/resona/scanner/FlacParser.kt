package app.resona.scanner

import java.io.InputStream

/**
 * Best-effort tag reader for FLAC files: reads the `VORBIS_COMMENT` block (type 4), the
 * `METADATA_BLOCK_PICTURE` (type 6) for embedded artwork, and `STREAMINFO` (block type 0)
 * duration. Not a full FLAC decoder — anything it cannot parse is left to the filename fallback.
 */
class FlacParser {

    fun parse(input: InputStream, sizeBytes: Long): AudioTags? {
        val buf = ReadAll.readAll(input)
        if (buf.size < 4 || buf[0] != 'f'.toByte() || buf[1] != 'L'.toByte() ||
            buf[2] != 'a'.toByte() || buf[3] != 'C'.toByte()
        ) return null

        var streamInfo: AudioTags? = null
        var vc: VorbisComment? = null
        var coverArt: ByteArray? = null
        var coverMime: String? = null

        var off = 4
        while (off + 4 <= buf.size) {
            val type = buf[off].toInt() and 0x7F
            val len = ((buf[off + 1].toInt() and 0xFF) shl 16) or
                ((buf[off + 2].toInt() and 0xFF) shl 8) or
                (buf[off + 3].toInt() and 0xFF)
            if (len < 0) break
            val data = off + 4
            when (type) {
                0 -> if (streamInfo == null) streamInfo = parseStreamInfo(buf, data, len)
                4 -> if (vc == null) vc = parseVorbisCommentBytes(buf, data, minOf(data + len, buf.size))
                6 -> if (coverArt == null) {
                    val pic = parsePicture(buf, data, len)
                    if (pic != null) { coverArt = pic.data; coverMime = pic.mime }
                }
            }
            if (len <= 0) break
            off = data + len
        }

        return AudioTags(
            title = vc?.title, artist = vc?.artist, albumArtist = vc?.albumArtist, album = vc?.album,
            trackNumber = vc?.trackNumber, year = vc?.year,
            durationMs = streamInfo?.durationMs, codec = "flac",
            coverArt = coverArt, coverArtMime = coverMime,
        )
    }

    // --- STREAMINFO ----------------------------------------------------------------------------

    private val KNOWN_RATES = intArrayOf(8000, 11025, 12000, 16000, 22050, 24000, 32000, 44100, 48000, 88200, 96000, 176400, 192000)

    /**
     * Best-effort: scan the STREAMINFO block for a packed field whose top 20 bits form a known
     * sample rate; the lower 36 bits of the same field are the total sample count.
     */
    private fun parseStreamInfo(buf: ByteArray, off: Int, len: Int): AudioTags? {
        val end = minOf(off + len, buf.size)
        if (len < 8) return null
        var i = off
        while (i + 8 <= end - 16) { // leave room for packed field + md5
            val packed = u64LE(buf, i)
            val rate = packed ushr 44 // top 20 bits
            if (KNOWN_RATES.indexOfFirst { it == rate.toInt() } >= 0) {
                val totalSamples = packed and 0xFFFFFFFFFFL // lower 36 bits
                return AudioTags(durationMs = if (totalSamples > 0 && rate > 0) totalSamples * 1000 / rate else null)
            }
            i++
        }
        return null
    }

    // --- METADATA_BLOCK_PICTURE -----------------------------------------------------------------

    private data class Picture(val mime: String, val data: ByteArray)

    private fun parsePicture(buf: ByteArray, off: Int, len: Int): Picture? {
        val end = minOf(off + len, buf.size)
        if (end < off + 8) return null
        var i = off
        val mimeLen = minOf(u32BE(buf, i), end - i - 4).coerceAtLeast(0); i += 4 + mimeLen
        val mime = if (i + 4 > end) {
            "image/png"
        } else {
            val s = buf.copyOfRange(i - mimeLen, i).toText(Charsets.ISO_8859_1)
            if (s.startsWith("image/")) s else "image/png"
        }
        // description (length + string)
        if (i + 4 > end) return null
        val descLen = u32BE(buf, i); i += 4 + descLen
        // width, height, depth, colors
        i += 16
        // data (length + data)
        if (i + 4 > end) return null
        val dataLen = u32BE(buf, i); i += 4
        if (dataLen <= 0 || i + dataLen > end) return null
        return Picture(mime, buf.copyOfRange(i, i + dataLen))
    }
}
