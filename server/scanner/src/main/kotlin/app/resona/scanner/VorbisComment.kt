package app.resona.scanner

/** VorbisComment layout shared by FLAC (type-4 block) and OGG (`\x03vorbis` packet). */
data class VorbisComment(
    val title: String? = null, val artist: String? = null, val albumArtist: String? = null,
    val album: String? = null, val year: Int? = null, val trackNumber: Int? = null,
)

/** Parses `[vendorLen(4)][vendor][count(4)][per comment: len(4)]["KEY=VALUE"]` from `data[start, end)`. */
fun parseVorbisCommentBytes(data: ByteArray, start: Int = 0, end: Int = data.size): VorbisComment? {
    val e = minOf(end, data.size)
    if (e <= start + 4) return null
    var i = start
    val vendorLen = u32LE(data, i); i += 4 + vendorLen
    if (i + 4 > e) return null
    val count = u32LE(data, i).coerceAtMost(1000); i += 4

    var title: String? = null
    var artist: String? = null
    var albumArtist: String? = null
    var album: String? = null
    var year: Int? = null
    var trackNumber: Int? = null
    for (c in 0 until count) {
        if (i + 4 > e) break
        val l = u32LE(data, i).coerceIn(0, e - i - 4); i += 4
        if (l <= 0 || i + l > e) break
        val kv = data.copyOfRange(i, i + l).toText(Charsets.ISO_8859_1)
        i += l
        val key = kv.substringBefore('=', "").uppercase()
        val value = kv.substringAfter('=', "").trim()
        if (value.isEmpty()) continue
        when (key) {
            "TITLE" -> title = value
            "ARTIST" -> artist = value
            "ALBUMARTIST" -> albumArtist = value
            "ALBUM" -> album = value
            "DATE" -> year = value.take(4).toIntOrNull() ?: year
            "TRACKNUMBER" -> trackNumber = value.substringBefore('/').toIntOrNull() ?: trackNumber
        }
    }
    return VorbisComment(title, artist, albumArtist, album, year, trackNumber)
}

fun u32LE(buf: ByteArray, i: Int): Int =
    (buf[i].toInt() and 0xFF) or ((buf[i + 1].toInt() and 0xFF) shl 8) or
        ((buf[i + 2].toInt() and 0xFF) shl 16) or ((buf[i + 3].toInt() and 0xFF) shl 24)

fun u32BE(buf: ByteArray, i: Int): Int =
    ((buf[i].toInt() and 0xFF) shl 24) or ((buf[i + 1].toInt() and 0xFF) shl 16) or
        ((buf[i + 2].toInt() and 0xFF) shl 8) or (buf[i + 3].toInt() and 0xFF)

fun u64LE(buf: ByteArray, i: Int): Long =
    (u32LE(buf, i).toLong() and 0xFFFFFFFFL) or (u32LE(buf, i + 4).toLong() shl 32)
