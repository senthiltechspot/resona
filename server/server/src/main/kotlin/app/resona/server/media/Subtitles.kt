package app.resona.server.media

import java.io.File

/**
 * Subtitle files that sit next to a local video: `Movie.srt`, `Movie.vtt`, `Movie.en.srt`,
 * `Movie.ta.vtt`, … Browsers only play WebVTT, so SRT is converted on the fly.
 *
 * Only files in the video's own folder whose name starts with the video's base name are ever
 * read, so a subtitle id can't point anywhere else.
 */
object Subtitles {

    data class Entry(
        /** The file name; doubles as the id the client sends back. */
        val id: String,
        /** Language code from the file name (`en`), or null for `Movie.srt`. */
        val lang: String?,
        /** Human label, e.g. `English`, `Tamil`, `Subtitles`. */
        val label: String,
        val format: String,
        val file: File,
    )

    private val EXTENSIONS = setOf("srt", "vtt")
    private const val MAX_BYTES = 2L * 1024 * 1024

    fun find(videoPath: String): List<Entry> {
        val video = File(videoPath)
        val dir = video.parentFile ?: return emptyList()
        val base = video.nameWithoutExtension
        val files = dir.listFiles() ?: return emptyList()
        return files.asSequence()
            .filter { it.isFile && it.extension.lowercase() in EXTENSIONS && it.length() <= MAX_BYTES }
            .filter { it.name.startsWith("$base.") }
            .map { f ->
                val middle = f.name.removePrefix("$base.").substringBeforeLast('.')
                val lang = middle.takeIf { it.isNotBlank() && it != f.extension }?.lowercase()
                Entry(f.name, lang, labelFor(lang), f.extension.lowercase(), f)
            }
            .sortedWith(compareBy({ it.lang != null }, { it.label }))
            .toList()
    }

    /** Reads one entry as WebVTT text. */
    fun readAsVtt(entry: Entry): String {
        val text = entry.file.readText(Charsets.UTF_8)
        return if (entry.format == "vtt") normalizeVtt(text) else srtToVtt(text)
    }

    fun srtToVtt(srt: String): String {
        val body = srt.removePrefix("﻿").replace("\r\n", "\n").replace('\r', '\n')
        val timing = Regex("""(\d{1,2}:\d{2}:\d{2}),(\d{1,3})""")
        val lines = body.lines().map { line -> if (line.contains("-->")) line.replace(timing) { "${it.groupValues[1]}.${it.groupValues[2].padEnd(3, '0')}" } else line }
        return "WEBVTT\n\n" + lines.joinToString("\n").trim() + "\n"
    }

    private fun normalizeVtt(vtt: String): String {
        val body = vtt.removePrefix("﻿").replace("\r\n", "\n").replace('\r', '\n')
        return if (body.trimStart().startsWith("WEBVTT")) body else "WEBVTT\n\n$body"
    }

    private val LANGUAGES = mapOf(
        "en" to "English", "eng" to "English", "ta" to "Tamil", "tam" to "Tamil", "hi" to "Hindi", "te" to "Telugu",
        "ml" to "Malayalam", "kn" to "Kannada", "es" to "Spanish", "fr" to "French", "de" to "German", "it" to "Italian",
        "pt" to "Portuguese", "ja" to "Japanese", "ko" to "Korean", "zh" to "Chinese", "ar" to "Arabic", "ru" to "Russian",
        "nl" to "Dutch", "sv" to "Swedish", "pl" to "Polish", "tr" to "Turkish",
    )

    private fun labelFor(lang: String?): String = when {
        lang == null -> "Subtitles"
        LANGUAGES.containsKey(lang) -> LANGUAGES.getValue(lang)
        lang.startsWith("en") -> "English (" + lang + ")"
        else -> lang.uppercase()
    }
}
