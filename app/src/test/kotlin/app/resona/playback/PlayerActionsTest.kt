package app.resona.playback

import app.resona.core.data.LibraryTrackRow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlayerActionsTest {
    @Test fun `unsynced playing track still has favorite and playlist identity`() {
        val row = resolveActionTrack(emptyList(), "a", "mbid:1", "remote", "Song", "Artist", null, 2000)
        assertEquals("remote", row?.remoteId)
        assertEquals("mbid:1", row?.recordingId)
    }
    @Test fun `remote fallback uses canonical recording from correct account`() {
        val row = LibraryTrackRow("canonical", "Song", 0, null, null, "remote", "a")
        assertEquals(row, resolveActionTrack(listOf(row.copy(accountId = "b"), row), "a", "old", "remote", "", null, null, 0))
    }
    @Test fun `missing provider identity cannot cause a mutation`() {
        assertNull(resolveActionTrack(emptyList(), "a", "recording", null, "Song", null, null, 0))
    }
}
