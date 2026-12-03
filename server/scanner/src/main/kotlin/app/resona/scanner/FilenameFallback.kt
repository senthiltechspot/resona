package app.resona.scanner

import java.io.File

/** When a file's parser finds no tags, derive best-effort ones from the name. */
object FilenameFallback {

    fun tagsFor(name: String): AudioTags = AudioTags(
        title = titleFromPath(name),
        artist = null,
        durationMs = 0,
    )

    /** `Artist - Title.mp3` → title part; strips leading track numbers like `07.`. */
    fun titleFromPath(path: String): String {
        val base = File(path).nameWithoutExtension
        val parts = base.split(" - ", limit = 2)
        val title = if (parts.size == 2) parts[1] else base
        return title.trim()
            .replace(Regex("^\\d{1,3}[\\s._-]+"), "")
            .takeIf { it.isNotEmpty() }
            ?: base
    }

    /** Best-effort artist from `Artist - Title.mp3` naming. */
    fun artistFromPath(path: String): String? =
        File(path).nameWithoutExtension.split(" - ", limit = 2).takeIf { it.size == 2 }?.firstOrNull()?.trim()
}
