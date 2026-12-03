package app.resona.server.lyrics

/**
 * Turns YouTube-style titles and channel names into values lyrics databases can match:
 * `"Song (Official Music Video) | Label"` → `"Song"`, `"Artist - Topic"` → `"Artist"`.
 * Cleaning is best-effort: the raw title is still queried as a fallback.
 */
object TitleCleaner {

    private val BRACKET_NOISE = Regex(
        "(?i)[\\(\\[][^\\)\\]]*(official|video|audio|lyric|visuali[sz]er|music video|hd|4k|remaster|live|cover)[^\\)\\]]*[\\)\\]]",
    )
    private val SUFFIX_NOISE = Regex(
        "(?i)\\s*[-–—]\\s*(official\\s+)?(music\\s+)?(video|audio|lyric[s]?\\s+video|visuali[sz]er)\\b.*$",
    )
    private val FEATURED = Regex("(?i)\\s+(feat\\.?|ft\\.?|featuring)\\s+.*$")
    private val SPACES = Regex("\\s{2,}")

    fun cleanTitle(raw: String): String {
        var title = raw.replace('｜', '|').substringBefore('|').trim()
        title = BRACKET_NOISE.replace(title, " ")
        title = SUFFIX_NOISE.replace(title, "")
        title = FEATURED.replace(title, "")
        title = SPACES.replace(title, " ").trim().trim('-', '–', '—', ':', ' ')
        return title.ifBlank { raw.trim() }
    }

    fun cleanArtist(raw: String): String {
        var artist = raw.replace('｜', '|').substringBefore('|').trim()
        artist = artist.replace(Regex("(?i)\\s*-\\s*topic$"), "")
        artist = artist.replace(Regex("(?i)\\s*vevo$"), "")
        artist = SPACES.replace(artist, " ").trim()
        return artist.ifBlank { raw.trim() }
    }
}
