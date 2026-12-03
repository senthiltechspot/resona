package app.resona.scanner

import java.io.InputStream

/**
 * Best-effort MPEG audio (MP3) tag reader: ID3v2.4/v2.3 frames (TIT2/TPE1/TPE2/TALB/TPOS/TRCK/
 * TYER/TDRC) + ID3v1 fallback, plus a duration estimate from the first frame header or ID3v1 TLEN.
 * Not a full MPEG/ID3 decoder — anything it cannot parse is left to the filename fallback.
 */
class Mp3Parser {

    fun parse(input: InputStream, sizeBytes: Long): AudioTags? {
        val buf = ReadAll.readAll(input)
        if (buf.size < 12) return null
        val v2End = readId3v2(buf)
        val tags = if (v2End > 0) parseId3v2Frames(buf, v2End) else AudioTags()
        val id3v1 = if (tags.durationMs == null) readId3v1(buf) else null
        val durationMs = tags.durationMs ?: estimateDuration(buf, v2End, sizeBytes)
        return tags.copy(
            title = tags.title ?: id3v1?.title,
            artist = tags.artist ?: id3v1?.artist,
            album = tags.album ?: id3v1?.album,
            year = tags.year ?: id3v1?.year,
            durationMs = durationMs,
        )
    }

    // --- ID3v2 header --------------------------------------------------------------------------

    private fun readId3v2(buf: ByteArray): Int {
        if (buf.size < 10) return 0
        val magic = buf.copyOfRange(0, 3).toText(Charsets.ISO_8859_1)
        if (magic != "ID3") return 0
        val major = buf[3].toInt() and 0xFF
        if (major != 2 && major != 3 && major != 4) return 0
        val size = ((buf[6].toInt() and 0x7F) shl 21) or
            ((buf[7].toInt() and 0x7F) shl 14) or
            ((buf[8].toInt() and 0x7F) shl 7) or
            (buf[9].toInt() and 0x7F)
        return 10 + size
    }

    // --- ID3v2 frames --------------------------------------------------------------------------

    private fun parseId3v2Frames(buf: ByteArray, v2End: Int): AudioTags {
        var tags = AudioTags()
        var coverArt: ByteArray? = null
        var coverMime: String? = null
        var coverType = -1
        var off = 10
        while (off + 6 <= v2End && off + 6 <= buf.size) {
            val major = buf[3].toInt() and 0xFF
            // Frame IDs: v2.3/v2.4 use 4-byte ids ("TIT2", "TPE1"...); v2.2 uses 3-byte ("TT2").
            val id = if (major == 2) buf.copyOfRange(off, off + 3).toText(Charsets.ISO_8859_1)
            else buf.copyOfRange(off, off + 4).toText(Charsets.ISO_8859_1)
            // Size: v2.3 plain BE at off+4; v2.4 syncsafe at off+4; v2.2 3-byte at off+3.
            val size = when (major) {
                2 -> ((buf[off + 3].toInt() and 0xFF) shl 16) or
                    ((buf[off + 4].toInt() and 0xFF) shl 8) or
                    (buf[off + 5].toInt() and 0xFF)
                4 -> syncsafe4(buf, off + 4)
                else -> u32be(buf, off + 4)
            }
            // Frame data starts after id(3|4) + size(4) + flags(2) = off+10 (v2.2: off+6).
            val dataStart = if (major == 2) off + 6 else off + 10
            if (size <= 0 || off + 10 + size > v2End + 40) break
            val dataEnd = minOf(dataStart + size, buf.size)
            when (id) {
                "TIT2", "TT2" -> tags = tags.copy(title = textAtom(buf, dataStart, dataEnd))
                "TPE1", "TP1" -> tags = tags.copy(artist = textAtom(buf, dataStart, dataEnd))
                "TPE2", "TP2" -> tags = tags.copy(albumArtist = textAtom(buf, dataStart, dataEnd))
                "TALB", "TAL" -> tags = tags.copy(album = textAtom(buf, dataStart, dataEnd))
                "TYER", "TDRC", "TDA" -> tags = tags.copy(year = textAtom(buf, dataStart, dataEnd)?.take(4)?.toIntOrNull())
                "TRCK", "TRK" -> tags = tags.copy(trackNumber = firstIntInText(buf, dataStart, dataEnd))
                "TPOS", "TPA" -> tags = tags.copy(discNumber = firstIntInText(buf, dataStart, dataEnd))
                "APIC", "PICT" -> {
                    val pic = parseApic(buf, dataStart, dataEnd)
                    if (pic != null) {
                        if (pic.type == 0 && coverType == -1) {
                            if (coverArt == null) { coverArt = pic.data; coverMime = pic.mime; coverType = pic.type }
                        } else if (coverArt == null || coverType == 0) {
                            coverArt = pic.data; coverMime = pic.mime; coverType = pic.type
                        }
                    }
                }
            }
            var next = dataStart + size
            if (major == 4 && (buf[5].toInt() and 0x10) != 0) next += 10 // ID3v2.4 tag-header footer
            off = next
        }
        return tags.copy(coverArt = coverArt, coverArtMime = coverMime)
    }

    private fun syncsafe4(buf: ByteArray, i: Int): Int =
        ((buf[i].toInt() and 0xFF) shl 21) or
            ((buf[i + 1].toInt() and 0x7F) shl 14) or
            ((buf[i + 2].toInt() and 0x7F) shl 7) or
            (buf[i + 3].toInt() and 0x7F)

    private fun u32be(buf: ByteArray, i: Int): Int =
        ((buf[i].toInt() and 0xFF) shl 24) or
            ((buf[i + 1].toInt() and 0xFF) shl 16) or
            ((buf[i + 2].toInt() and 0xFF) shl 8) or
            (buf[i + 3].toInt() and 0xFF)

    /** Decode a text frame: [encoding(1)][text bytes, NUL-terminated]. */
    private fun textAtom(buf: ByteArray, start: Int, end: Int): String? {
        if (start >= end) return null
        val enc = buf[start].toInt() and 0xFF
        val raw = buf.copyOfRange(start + 1, end)
        return decodeText(raw, enc)
    }

    private fun decodeText(raw: ByteArray, enc: Int): String {
        val chars = when (enc) {
            1, 2 -> when {
                raw.size >= 2 && raw[0] == 0xFE.toByte() -> String(raw.copyOfRange(2, raw.size), Charsets.UTF_16BE)
                raw.size >= 2 && raw[0] == 0xFF.toByte() -> String(raw.copyOfRange(2, raw.size), Charsets.UTF_16LE)
                else -> String(raw, Charsets.UTF_16LE)
            }
            3 -> String(raw, Charsets.UTF_8)
            else -> String(raw, Charsets.ISO_8859_1)
        }
        return chars.trimEnd { it == '\u0000' || it == ' ' }
    }

    private fun firstIntInText(buf: ByteArray, start: Int, end: Int): Int? =
        textAtom(buf, start, end)?.let { text -> Regex("\\d+").find(text)?.value?.toIntOrNull() }

    private data class Apic(val type: Int, val mime: String, val data: ByteArray)

    private fun parseApic(buf: ByteArray, start: Int, end: Int): Apic? {
        if (start >= end) return null
        val enc = buf[start].toInt() and 0xFF
        var i = start + 1
        // MIME string, NUL-terminated
        val mimeStart = i
        while (i < end && buf[i] != 0.toByte()) i++
        if (i >= end) return null
        val mime = buf.copyOfRange(mimeStart, i).toText(Charsets.ISO_8859_1)
        i++ // skip NUL
        if (i >= end) return null
        val picType = buf[i].toInt() and 0xFF
        i++
        // description, NUL-terminated
        while (i < end && buf[i] != 0.toByte()) i++
        i++ // skip NUL
        if (i >= end) return null
        val blob = buf.copyOfRange(i, end)
        return Apic(type = picType, mime = mime.ifBlank { detectMime(blob) }, data = blob)
    }

    private fun detectMime(blob: ByteArray): String = when {
        blob.size >= 3 && blob[0] == 0xFF.toByte() && blob[1] == 0xD8.toByte() -> "image/jpeg"
        blob.size >= 4 && blob[0] == 0x89.toByte() && blob[1] == 'P'.toByte() -> "image/png"
        else -> "image/png"
    }

    // --- ID3v1 ---------------------------------------------------------------------------------

    private data class Id3v1(val title: String?, val artist: String?, val album: String?, val year: Int?)

    private fun readId3v1(buf: ByteArray): Id3v1? {
        if (buf.size < 128) return null
        val off = buf.size - 128
        if (buf[off] != 'T'.code.toByte() || buf[off + 1] != 'A'.code.toByte() || buf[off + 2] != 'G'.code.toByte()) return null
        val title = text30(buf, off + 3)
        val artist = text30(buf, off + 33)
        val album = text30(buf, off + 63)
        val year = text30(buf, off + 93)?.take(4)?.toIntOrNull()
        return Id3v1(title, artist, album, year)
    }

    private fun text30(buf: ByteArray, start: Int): String? {
        if (start + 30 > buf.size) return null
        val s = buf.copyOfRange(start, start + 30).toText(Charsets.ISO_8859_1).trimEnd { it < ' ' || it == '\u0000' }
        return s.takeIf { it.isNotEmpty() }
    }

    // --- duration estimate ---------------------------------------------------------------------

    private fun estimateDuration(buf: ByteArray, tagEnd: Int, sizeBytes: Long): Long? {
        val bitrate = firstFrameBitrate(buf, tagEnd) ?: return null
        val total = (sizeBytes.takeIf { it > 0 } ?: buf.size.toLong()) - tagEnd
        if (total <= 0 || bitrate <= 0) return null
        // bitrate is kbps: duration(ms) = bytes * 8 / kbps.
        return (total * 8L / bitrate).coerceAtLeast(0)
    }

    /**
     * Best-effort bitrate (kbps) from the first MPEG-1/2/2.5 Layer III frame header at [start].
     */
    private fun firstFrameBitrate(buf: ByteArray, start: Int): Int? {
        if (start + 4 > buf.size) return null
        val b0 = buf[start].toInt() and 0xFF
        val b1 = buf[start + 1].toInt() and 0xFF
        val b2 = buf[start + 2].toInt() and 0xFF
        if (b0 != 0xFF || (b1 and 0xE0) != 0xE0) return null
        val version = (b1 ushr 3) and 3
        val layer = (b1 ushr 1) and 3
        if (layer != 1) return null // duration estimation targets Layer III
        val index = (b2 ushr 4) and 0xF
        val sampleRates = when (version) {
            3 -> intArrayOf(44100, 48000, 32000)
            2 -> intArrayOf(22050, 24000, 16000)
            0 -> intArrayOf(11025, 12000, 8000)
            else -> return null
        }
        val rates = when (version) {
            3 -> intArrayOf(32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320)
            else -> intArrayOf(8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160)
        }
        val srIndex = (b2 ushr 2) and 3
        if (srIndex >= sampleRates.size) return null
        if (index < 1 || index > rates.size) return null
        return rates[index - 1]
    }
}
