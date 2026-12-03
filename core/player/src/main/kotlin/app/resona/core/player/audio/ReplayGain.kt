package app.resona.core.player.audio

import androidx.media3.common.Metadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment

/**
 * Best-effort ReplayGain. Pulls a *track* gain (dB) from stream metadata when the file carries it —
 * Vorbis comments on FLAC/OGG, an ID3 `TXXX` frame on MP3. Most transcoded server streams carry no
 * tags at all, so callers must treat a null result as "leave the volume alone".
 */
@UnstableApi
object ReplayGain {

    fun trackGainDb(metadata: Metadata?): Double? {
        metadata ?: return null
        for (i in 0 until metadata.length()) {
            when (val entry = metadata.get(i)) {
                is VorbisComment -> parseGain(entry.key, entry.value)?.let { return it }
                is TextInformationFrame -> {
                    val description = entry.description
                    val value = entry.values.firstOrNull()
                    if (entry.id == "TXXX" && description != null && value != null) {
                        parseGain(description, value)?.let { return it }
                    }
                }
                else -> Unit
            }
        }
        return null
    }

    fun millibels(db: Double): Int = (db * 100).toInt().coerceIn(-2000, 2000)

    private fun parseGain(key: String, value: String): Double? {
        if (!key.equals("REPLAYGAIN_TRACK_GAIN", ignoreCase = true) &&
            !key.equals("R128_TRACK_GAIN", ignoreCase = true)
        ) {
            return null
        }
        return value.trim().removeSuffix("dB").removeSuffix("DB").trim().toDoubleOrNull()
    }
}
