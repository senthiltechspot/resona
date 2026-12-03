package app.resona.scanner

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile

/**
 * Best-effort tag reader for MP4 containers (`.mp4`, `.m4a`, `.m4b`, `.alac`):
 * `moov/udta/meta/ilst` atoms (`©nam`, `©ART`, `aART`, `©alb`, `©day`, `trkn`, `disc`, `covr`
 * picture) plus `moov/mvhd` duration. Not a full MP4 box parser — anything it cannot parse is
 * left to the filename fallback.
 */
class Mp4Parser {

    fun parse(input: InputStream, sizeBytes: Long): AudioTags? = parseBytes(ReadAll.readAll(input))

    /**
     * Local files: walks the top-level boxes by seeking, so a `moov` box after a large `mdat`
     * (the default for many encoders, including ffmpeg without `+faststart`) is still found.
     * Only `ftyp` and `moov` are read; the media data is skipped.
     */
    fun parseFile(file: File): AudioTags? = runCatching {
        RandomAccessFile(file, "r").use { raf ->
            val length = raf.length()
            val out = ByteArrayOutputStream()
            var pos = 0L
            val header = ByteArray(16)
            var first = true
            while (pos + 8 <= length) {
                raf.seek(pos)
                raf.readFully(header, 0, 8)
                var size = u32be(header, 0).toLong()
                val type = String(header, 4, 4, Charsets.ISO_8859_1)
                if (first && type != "ftyp") return@use null
                first = false
                if (size == 1L) { raf.readFully(header, 8, 8); size = u64be(header, 8) }
                if (size == 0L) size = length - pos
                if (size < 8) break
                if ((type == "ftyp" || type == "moov") && size <= MAX_MOOV_BYTES) {
                    val box = ByteArray(size.toInt())
                    raf.seek(pos)
                    raf.readFully(box)
                    out.write(box)
                    if (type == "moov") break
                }
                pos += size
            }
            if (out.size() == 0) null else parseBytes(out.toByteArray())
        }
    }.getOrNull()

    private fun parseBytes(buf: ByteArray): AudioTags? {
        if (buf.size < 12 || buf.copyOfRange(4, 8).toText(Charsets.ISO_8859_1) != "ftyp") return null

        var title: String? = null
        var artist: String? = null
        var albumArtist: String? = null
        var album: String? = null
        var year: Int? = null
        var trackNumber: Int? = null
        var coverArt: ByteArray? = null
        var coverMime: String? = null
        var durationMs: Long? = null

        walkBoxes(buf, 0, buf.size.toLong()) { type, pos, end ->
            when (type) {
                "mvhd" -> durationMs = mp4Duration(buf, pos, end)
                "©nam" -> title = firstTextAtom(buf, pos, end)
                "©ART" -> artist = firstTextAtom(buf, pos, end)
                "aART" -> albumArtist = firstTextAtom(buf, pos, end)
                "©alb" -> album = firstTextAtom(buf, pos, end)
                "©day" -> year = firstTextAtom(buf, pos, end)?.toIntOrNull()
                "trkn" -> trackNumber = numberAtom(buf, pos, end)
                "covr" -> if (coverArt == null) {
                    coverArt = firstDataBlob(buf, pos, end)?.also { coverMime = mimeOf(it) }
                }
            }
        }

        return AudioTags(
            title = title, artist = artist, albumArtist = albumArtist, album = album,
            trackNumber = trackNumber, year = year, durationMs = durationMs,
            coverArt = coverArt, coverArtMime = coverMime,
        )
    }

    // --- box walk ------------------------------------------------------------------------------

    private val MAX_MOOV_BYTES = 64L * 1024 * 1024

    private val CONTAINERS = setOf("moov", "udta", "meta", "ilst", "trak", "mdia", "minf", "stbl")

    private fun walkBoxes(buf: ByteArray, from: Int, to: Long, on: (type: String, pos: Int, end: Long) -> Unit) {
        var pos = from
        while (pos + 8 <= to) {
            val size = u32be(buf, pos).toLong()
            if (size < 8) return
            var end = minOf(pos + size, to)
            if (size == 1L) end = minOf(pos + u64be(buf, pos + 8), to) // extended size
            val type = buf.copyOfRange(pos + 4, pos + 8).toText(Charsets.ISO_8859_1)
            on(type, pos, end)
            if (type in CONTAINERS) {
                val childStart = if (type == "meta") pos + 12 else pos + 8 // meta is a full box
                if (childStart.toLong() < end) walkBoxes(buf, childStart, end, on)
            }
            pos = end.toInt()
        }
    }

    // --- atoms ---------------------------------------------------------------------------------

    /** `mvhd` → duration in milliseconds (or null). */
    private fun mp4Duration(buf: ByteArray, pos: Int, end: Long): Long? {
        if (pos + 9 > end) return null
        val version = buf[pos + 8].toInt() and 0xFF
        val timescaleOffset = if (version == 0) 20 else 28
        val durationOffset = if (version == 0) 24 else 32
        val timescale = u32be(buf, pos + timescaleOffset).toLong()
        if (timescale == 0L) return null
        if (version == 0) {
            if (pos + durationOffset + 4 > end) return null
            return u32be(buf, pos + durationOffset).toLong() * 1000 / timescale
        }
        if (pos + durationOffset + 8 > end) return null
        return u64be(buf, pos + durationOffset) * 1000 / timescale
    }

    /** Text atom `©nam` etc.: first `data` child, decoded. */
    private fun firstTextAtom(buf: ByteArray, pos: Int, end: Long): String? {
        var p = pos + 8
        while (p + 8 <= end) {
            val size = u32be(buf, p).toLong()
            if (size < 8) break
            val type = buf.copyOfRange(p + 4, p + 8).toText(Charsets.ISO_8859_1)
            if (type == "data") {
                val dataEnd = minOf(p + size.toInt(), buf.size)
                val text = decodeText(buf.copyOfRange(p + 14, dataEnd))
                if (text.isNotBlank()) return text
                val alt = decodeText(buf.copyOfRange(p + 12, dataEnd))
                if (alt.isNotBlank()) return alt
            }
            p += size.toInt()
        }
        return null
    }

    /** `trkn`/`disc` number (first non-zero of (number, total)). */
    private fun numberAtom(buf: ByteArray, pos: Int, end: Long): Int? {
        var p = pos + 8
        while (p + 8 <= end) {
            val size = u32be(buf, p).toLong()
            if (size < 8) break
            val type = buf.copyOfRange(p + 4, p + 8).toText(Charsets.ISO_8859_1)
            if (type == "data") {
                val dataEnd = minOf(p + size.toInt(), buf.size)
                if (dataEnd >= p + 14) {
                    val number = u16at(buf, p + 12)
                    if (number != 0) return number
                    val number2 = u16at(buf, p + 14)
                    if (number2 != 0) return number2
                }
            }
            p += size.toInt()
        }
        return null
    }

    /** First `data` blob in a `covr` atom. */
    private fun firstDataBlob(buf: ByteArray, pos: Int, end: Long): ByteArray? {
        var p = pos + 8
        while (p + 8 <= end) {
            val size = u32be(buf, p).toLong()
            if (size < 8) break
            val type = buf.copyOfRange(p + 4, p + 8).toText(Charsets.ISO_8859_1)
            if (type == "data") {
                val dataEnd = minOf(p + size.toInt(), buf.size)
                if (dataEnd > p + 14) return buf.copyOfRange(p + 14, dataEnd)
                if (dataEnd > p + 12) return buf.copyOfRange(p + 12, dataEnd)
            }
            p += size.toInt()
        }
        return null
    }

    // --- helpers -------------------------------------------------------------------------------

    private fun u32be(buf: ByteArray, i: Int): Int =
        ((buf[i].toInt() and 0xFF) shl 24) or ((buf[i + 1].toInt() and 0xFF) shl 16) or
            ((buf[i + 2].toInt() and 0xFF) shl 8) or (buf[i + 3].toInt() and 0xFF)

    private fun u64be(buf: ByteArray, i: Int): Long =
        (u32be(buf, i).toLong() shl 32) or (u32be(buf, i + 4).toLong() and 0xFFFFFFFFL)

    private fun u16at(buf: ByteArray, i: Int): Int =
        ((buf[i].toInt() and 0xFF) shl 8) or (buf[i + 1].toInt() and 0xFF)

    private fun decodeText(raw: ByteArray): String {
        val bytes = raw.copyOf()
        var start = 0
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) start = 3
        while (start < bytes.size && (bytes[start] == 0.toByte() || bytes[start] == ' '.toByte())) start++
        var end = bytes.size
        while (end > start && (bytes[end - 1] == 0.toByte() || bytes[end - 1] == ' '.toByte())) end--
        val s = String(bytes, start, end - start, Charsets.UTF_8).ifBlank { String(bytes, start, end - start, Charsets.ISO_8859_1) }
        return s.trim()
    }

    private fun mimeOf(blob: ByteArray): String = when {
        blob.size >= 2 && blob[0] == 0xFF.toByte() && blob[1] == 0xD8.toByte() -> "image/jpeg"
        blob.size >= 4 && blob[0] == 0x89.toByte() && blob[1] == 'P'.toByte() && blob[2] == 'N'.toByte() -> "image/png"
        else -> "image/png"
    }
}
