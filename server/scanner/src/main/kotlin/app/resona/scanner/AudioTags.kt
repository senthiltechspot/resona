package app.resona.scanner

import java.io.InputStream
import java.nio.charset.Charset

/**
 * Tags read from one audio file (best-effort, zero external dependencies).
 * [durationMs] is an estimate — VBR duration is only known after playback.
 */
data class AudioTags(
    val title: String? = null,
    val artist: String? = null,
    val albumArtist: String? = null,
    val album: String? = null,
    val trackNumber: Int? = null,
    val discNumber: Int? = null,
    val year: Int? = null,
    val durationMs: Long? = null,
    val codec: String? = null,
    val mimeType: String? = null,
    val coverArt: ByteArray? = null,
    val coverArtMime: String? = null,
) {
    /** Best-effort artist label used for grouping and IDs. */
    val displayArtist: String get() = artist ?: albumArtist ?: "Unknown artist"
}

object ReadAll {
    /** Cap on how much of a file the parsers read — metadata lives in headers/footers/atoms. */
    const val MAX_READ = 6 * 1024 * 1024
    fun readAll(input: InputStream): ByteArray = input.readNBytes(MAX_READ)
}

/** `String(bytes, offset, length, charset)` via a stable extension for readability. */
fun ByteArray.toText(charset: Charset): String = String(this, 0, size, charset)
