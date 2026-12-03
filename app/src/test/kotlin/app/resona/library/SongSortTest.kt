package app.resona.library

import app.resona.core.data.LibraryTrackRow
import kotlin.test.Test
import kotlin.test.assertEquals

class SongSortTest {
    private fun row(title: String, added: Long?, artist: String? = null, year: Int? = null, durationMs: Long = 1000) =
        LibraryTrackRow(
            recordingId = title, title = title, durationMs = durationMs, artistName = artist, albumTitle = null,
            remoteId = title, accountId = "acc", albumYear = year, addedAtEpochMs = added,
        )

    private val rows = listOf(row("b", 200, "Zed", 2001, 3000), row("a", null, "Amy", null, 2000), row("c", 300, null, 2020, 1000))

    @Test
    fun defaultKeepsTheListsOwnOrder() = assertEquals(listOf("b", "a", "c"), rows.sortedSongs(SongSort.Default).map { it.title })

    @Test
    fun dateAddedPutsUnknownDatesLastBothWays() {
        assertEquals(listOf("c", "b", "a"), rows.sortedSongs(SongSort.AddedNewest).map { it.title })
        assertEquals(listOf("b", "c", "a"), rows.sortedSongs(SongSort.AddedOldest).map { it.title })
    }

    @Test
    fun otherOrders() {
        assertEquals(listOf("c", "b", "a"), rows.sortedSongs(SongSort.TitleZa).map { it.title })
        assertEquals(listOf("a", "b", "c"), rows.sortedSongs(SongSort.Artist).map { it.title })
        assertEquals(listOf("c", "b", "a"), rows.sortedSongs(SongSort.YearNewest).map { it.title })
        assertEquals(listOf("b", "a", "c"), rows.sortedSongs(SongSort.DurationLongest).map { it.title })
    }

    @Test
    fun unknownSavedValueFallsBackToDefault() = assertEquals(SongSort.Default, SongSort.parse("Bogus"))
}
