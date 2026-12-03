package app.resona.server.lyrics

import java.io.File

/**
 * Reads sidecar lyrics for a track: `<track-stem>.lrc` (case-insensitive extension, same stem
 * as the audio file) or `<track-stem>.txt`. Navidrome-compatible — just a file next to the
 * music. Nothing is indexed: the files stay canonical.
 */
object LocalLrcFinder {

    fun find(trackPath: String): LrcLibClient.Lyrics? {
        val stem = trackPath.substringBeforeLast('.', trackPath)
        val candidates = listOf("$stem.lrc", "$stem.LRC", "$stem.txt", "$stem.TXT")
        for (candidate in candidates) {
            val file = File(candidate)
            if (file.isFile) {
                return try {
                    parseLrc(file.readText())
                } catch (_: Exception) { null }
            }
        }
        return null
    }

    /**
     * Parse LRC text into `synced` (lines as `[mm:ss.xx] Text`, blank when no timestamps) and
     * `plain` (text-only lines). Supports `[ti:...]`, `[ar:...]` metadata tags (ignored) and
     * multi-timestamp lines (`[00:12.00][00:27.00] text`).
     */
    fun parseLrc(text: String): LrcLibClient.Lyrics {
        val synced = mutableListOf<String>()
        val plain = mutableListOf<String>()
        val timestamps = Regex("\\[(\\d+):(\\d+(?:\\.\\d+)?)\\]")
        for (raw in text.lines()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            val matches = timestamps.findAll(line).toList()
            if (matches.isEmpty()) {
                plain += line
                continue
            }
            val textPart = line.substringAfterLast("]").trim()
            if (textPart.isEmpty()) continue
            for (m in matches) {
                val minutes = m.groupValues[1].toLongOrNull() ?: continue
                val secondsStr = m.groupValues[2]
                val seconds = secondsStr.toDoubleOrNull() ?: continue
                val startMs = (minutes * 60 + seconds.toLong()) * 1000 + fractionalMs(secondsStr)
                synced += formatLrcTime(startMs) + " " + textPart
            }
        }
        return LrcLibClient.Lyrics(synced.joinToString("\n"), plain.joinToString("\n"))
    }

    /** Fractional part of the LRC timestamp (centiseconds, but accept ms when 3 digits). */
    private fun fractionalMs(secondsStr: String): Long {
        val frac = secondsStr.substringAfter(".", "")
        if (frac.isEmpty()) return 0
        return when (frac.length) {
            1 -> frac.toLong() * 100
            2 -> frac.toLong() * 10
            else -> frac.take(3).toLong()
        } * 1L // ms
    }

    private fun formatLrcTime(ms: Long): String = String.format("[%02d:%02d.%02d]", ms / 60000, (ms / 1000) % 60, (ms / 10) % 100)
}
