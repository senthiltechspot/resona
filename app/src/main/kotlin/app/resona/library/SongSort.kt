package app.resona.library

import androidx.annotation.StringRes
import app.resona.R
import app.resona.core.data.LibraryTrackRow
import app.resona.core.model.Track

/**
 * How a song list is ordered. [Default] keeps the list's own order — A–Z for the library, the
 * playlist's order, most recent first for history — and is what each screen calls it in [label].
 * Sorting only changes what is shown (and so the play order); it never rewrites a playlist.
 */
enum class SongSort {
    Default, AddedNewest, AddedOldest, TitleZa, Artist, Album, YearNewest, DurationLongest;

    @StringRes
    fun label(@StringRes defaultLabel: Int): Int = when (this) {
        Default -> defaultLabel
        AddedNewest -> R.string.sort_added_newest
        AddedOldest -> R.string.sort_added_oldest
        TitleZa -> R.string.sort_title_za
        Artist -> R.string.sort_artist
        Album -> R.string.sort_album
        YearNewest -> R.string.sort_year_newest
        DurationLongest -> R.string.sort_duration_longest
    }

    companion object {
        fun parse(name: String?): SongSort = entries.firstOrNull { it.name == name } ?: Default
    }
}

/** The fields a sort needs, so library rows and provider tracks share one ordering. */
private class SortKey(
    val title: String,
    val artist: String?,
    val album: String?,
    val year: Int?,
    val addedAt: Long?,
    val durationMs: Long,
)

private val byTitle = compareBy<SortKey, String>(String.CASE_INSENSITIVE_ORDER) { it.title }

private fun comparatorFor(sort: SongSort): Comparator<SortKey>? = when (sort) {
    SongSort.Default -> null
    // Unknown dates sort last either way, so "newest" never opens with undated songs.
    SongSort.AddedNewest -> compareBy<SortKey> { it.addedAt == null }.thenByDescending { it.addedAt }.then(byTitle)
    SongSort.AddedOldest -> compareBy<SortKey> { it.addedAt == null }.thenBy { it.addedAt }.then(byTitle)
    // Not Comparator.reversed(): that is API 24 and the app supports 23.
    SongSort.TitleZa -> compareByDescending<SortKey, String>(String.CASE_INSENSITIVE_ORDER) { it.title }
    SongSort.Artist -> compareBy<SortKey> { it.artist.isNullOrBlank() }
        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.artist.orEmpty() }.then(byTitle)
    SongSort.Album -> compareBy<SortKey> { it.album.isNullOrBlank() }
        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.album.orEmpty() }.then(byTitle)
    SongSort.YearNewest -> compareBy<SortKey> { it.year == null }.thenByDescending { it.year }.then(byTitle)
    SongSort.DurationLongest -> compareByDescending<SortKey> { it.durationMs }.then(byTitle)
}

private fun <T> List<T>.sortedWithKey(sort: SongSort, key: (T) -> SortKey): List<T> {
    val comparator = comparatorFor(sort) ?: return this
    return map { it to key(it) }.sortedWith { a, b -> comparator.compare(a.second, b.second) }.map { it.first }
}

fun List<LibraryTrackRow>.sortedSongs(sort: SongSort): List<LibraryTrackRow> = sortedWithKey(sort) {
    SortKey(it.title, it.artistName, it.albumTitle, it.albumYear, it.addedAtEpochMs, it.durationMs)
}

/** Sorts tracks, keeping each one's index in the unsorted list (for removal and selection). */
fun List<Track>.sortedTracksIndexed(sort: SongSort): List<IndexedValue<Track>> = withIndex().toList().sortedWithKey(sort) {
    val t = it.value
    SortKey(t.title, t.artist.name, t.album?.title, t.album?.year, t.addedAtEpochMs, t.durationMs)
}

fun List<Track>.sortedTracks(sort: SongSort): List<Track> = sortedTracksIndexed(sort).map { it.value }
