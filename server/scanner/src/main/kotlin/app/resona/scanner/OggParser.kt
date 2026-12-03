package app.resona.scanner

import java.io.InputStream

/**
 * Best-effort tag reader for OGG files (Vorbis comments; Opus shares the format): finds the
 * `\x03vorbis` comment packet and parses it with the shared [parseVorbisCommentBytes]. Duration
 * is not estimated here (0) — playback streams.
 */
class OggParser {

    fun parse(input: InputStream, sizeBytes: Long): AudioTags? {
        val buf = ReadAll.readAll(input)
        if (buf.size < 8) return null
        val commentStart = findCommentPacket(buf) ?: return null
        val vc = parseVorbisCommentBytes(buf, commentStart, buf.size) ?: return null
        val codec = if (buf.toText(Charsets.ISO_8859_1).contains("OpusTags")) "opus" else "vorbis"
        return AudioTags(
            title = vc.title, artist = vc.artist, albumArtist = vc.albumArtist,
            album = vc.album, trackNumber = vc.trackNumber, year = vc.year, codec = codec,
        )
    }

    private fun findCommentPacket(buf: ByteArray): Int? {
        var i = 0
        while (i + 7 < buf.size) {
            if (buf[i] == 0x03.toByte() &&
                buf[i + 1] == 'v'.toByte() && buf[i + 2] == 'o'.toByte() &&
                buf[i + 3] == 'r'.toByte() && buf[i + 4] == 'b'.toByte() &&
                buf[i + 5] == 'i'.toByte() && buf[i + 6] == 's'.toByte()
            ) return i + 7 // past the "type + 'vorbis'" packet header
            i++
        }
        return null
    }
}
