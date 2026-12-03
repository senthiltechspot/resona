package app.resona.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class PlaybackQueueTest {
    private val artist = Artist(ArtistId("artist"), "Resona")
    private val track = Track(
        TrackId("track"), RecordingId("recording"), ProviderId("fake"), ProviderAccountId("account"),
        "track", "Signal", artist, durationMs = 1_000,
    )

    @Test fun repeatedTrackIsAllowedWithStableEntryIds() {
        val queue = PlaybackQueue(
            entries = listOf(PlaylistEntry("one", track), PlaylistEntry("two", track)),
            currentEntryId = "one",
        )
        assertEquals(2, queue.entries.size)
    }

    @Test fun duplicateEntryIdIsRejected() {
        assertFailsWith<IllegalArgumentException> {
            PlaybackQueue(listOf(PlaylistEntry("same", track), PlaylistEntry("same", track)))
        }
    }
}
