package app.resona.core.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ResonaDatabaseTest {
    private lateinit var database: ResonaDatabase
    private lateinit var dao: LibraryDao

    @Before fun createDatabase() {
        database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), ResonaDatabase::class.java)
            .allowMainThreadQueries().build()
        dao = database.libraryDao()
    }

    @After fun closeDatabase() = database.close()

    @Test fun repeatedPlaylistTracksRemainDistinctAndOrdered() = runBlocking {
        dao.upsertRecordings(listOf(RecordingEntity("recording", "Repeated", 1_000)))
        dao.upsertPlaylist(PlaylistEntity("playlist", "Duplicates are valid"))
        dao.replacePlaylistEntries("playlist", listOf(
            PlaylistEntryEntity("entry-1", "playlist", "recording", 1000),
            PlaylistEntryEntity("entry-2", "playlist", "recording", 2000),
        ))
        assertEquals(listOf("entry-1", "entry-2"), dao.playlistEntries("playlist").map { it.id })
    }

    @Test fun deletingOneAccountPreservesRecordingOwnedByAnotherSource() = runBlocking {
        dao.upsertAccount(ProviderAccountEntity("one", "navidrome", "One", "credential-one"))
        dao.upsertAccount(ProviderAccountEntity("two", "navidrome", "Two", "credential-two"))
        dao.upsertRecordings(listOf(RecordingEntity("recording", "தமிழ் – Café 🎵", 1_000)))
        dao.upsertSources(listOf(
            TrackSourceEntity("one", "42", "recording"),
            TrackSourceEntity("two", "42", "recording"),
        ))
        dao.removeAccountAndOrphanRecordings("one")
        assertEquals(listOf("recording"), dao.observeRecordings().first().map { it.id })
    }

    @Test fun repositoryReadsFromLocalDatabaseWithoutProvider() = runBlocking {
        dao.upsertRecordings(listOf(RecordingEntity("offline", "Offline", 3_000, year = null, language = null)))
        val repository = OfflineFirstLibraryRepository(dao)
        assertEquals("offline", repository.recordings().first().single().id)
    }

    @Test fun libraryTrackRowJoinsArtistAlbumAndOneAvailableSource() = runBlocking {
        dao.upsertAccount(ProviderAccountEntity("acc", "navidrome", "Home", "cred"))
        dao.upsertArtists(listOf(ArtistEntity("ar1", "Signal Collective")))
        dao.upsertAlbums(listOf(AlbumEntity("al1", "Afterglow", "ar1", 2026)))
        dao.upsertLibraryGraph(
            artists = emptyList(),
            albums = emptyList(),
            recordings = listOf(RecordingEntity("rec1", "Night Drive", 356_000)),
            sources = listOf(TrackSourceEntity("acc", "song-1", "rec1", "al1", "ar1", available = true)),
        )
        val rows = dao.observeLibraryTracks("acc").first()
        assertEquals(1, rows.size)
        assertEquals("Signal Collective", rows.single().artistName)
        assertEquals("Afterglow", rows.single().albumTitle)
        assertEquals("song-1", dao.availableSource("rec1")?.remoteId)
    }

    @Test fun unavailableSourceIsExcludedFromLibraryAndResolution() = runBlocking {
        dao.upsertAccount(ProviderAccountEntity("acc", "navidrome", "Home", "cred"))
        dao.upsertLibraryGraph(
            emptyList(), emptyList(),
            listOf(RecordingEntity("rec1", "Gone", 1_000)),
            listOf(TrackSourceEntity("acc", "song-1", "rec1", available = false)),
        )
        assertEquals(emptyList<LibraryTrackRow>(), dao.observeLibraryTracks("acc").first())
        assertEquals(null, dao.availableSource("rec1"))
    }

    /**
     * Regression: after switching servers the old account's rows stayed in the library, so its
     * foreign ids went to the new provider and no artwork loaded; a recording on both servers
     * could also resolve to the old server's source. Only the requested account's source counts.
     */
    @Test fun libraryAndHistoryShowOnlyTheRequestedAccountsSources() = runBlocking {
        dao.upsertAccount(ProviderAccountEntity("old", "jellyfin", "Old", "cred-old"))
        dao.upsertAccount(ProviderAccountEntity("new", "opensubsonic", "New", "cred-new"))
        dao.upsertLibraryGraph(
            emptyList(), emptyList(),
            listOf(RecordingEntity("shared", "On both", 1_000), RecordingEntity("oldOnly", "Old only", 1_000)),
            listOf(
                TrackSourceEntity("old", "jf-1", "shared", coverArtId = "jf-art", addedAtEpochMs = 5),
                TrackSourceEntity("new", "nd-1", "shared", coverArtId = "nd-art", addedAtEpochMs = 7),
                TrackSourceEntity("old", "jf-2", "oldOnly", coverArtId = "jf-art-2"),
            ),
        )

        val rows = dao.observeLibraryTracks("new").first()
        assertEquals(listOf("shared"), rows.map { it.recordingId })
        assertEquals("nd-1", rows.single().remoteId)
        assertEquals("nd-art", rows.single().coverArtId)
        assertEquals(7L, rows.single().addedAtEpochMs)
        assertEquals(2, dao.sourceCount("old"))
        assertEquals(1, dao.sourceCount("new"))
        assertEquals(0, dao.sourceCount("never-synced"))
    }

    @Test fun replaceQueueSwapsTheWholePersistedQueue() = runBlocking {
        dao.upsertRecordings(listOf(RecordingEntity("rec1", "A", 1), RecordingEntity("rec2", "B", 1)))
        dao.replaceQueue(listOf(QueueEntryEntity("q1", "rec1", "acc", 0, "library")))
        dao.replaceQueue(listOf(
            QueueEntryEntity("q2", "rec2", "acc", 0, "library"),
            QueueEntryEntity("q3", "rec1", "acc", 1, "library"),
        ))
        assertEquals(listOf("q2", "q3"), dao.observeQueue().first().map { it.id })
    }

    @Test fun failedPageRollsBackRecordingsAndSourcesTogether() = runBlocking {
        assertThrows(android.database.sqlite.SQLiteConstraintException::class.java) {
            runBlocking {
                dao.upsertLibraryPage(
                    listOf(RecordingEntity("rolled-back", "Rollback", 1_000)),
                    listOf(TrackSourceEntity("missing-account", "remote", "rolled-back")),
                )
            }
        }
        assertEquals(emptyList<RecordingEntity>(), dao.observeRecordings().first())
    }

    @Test fun interruptedPageReplayIsIdempotentForRecordingsAndSources() = runBlocking {
        dao.upsertAccount(ProviderAccountEntity("acc", "navidrome", "Home", "cred"))
        val recording = RecordingEntity("rec1", "Original", 1_000)
        val source = TrackSourceEntity("acc", "song-1", "rec1", streamRevision = "r1")
        dao.upsertLibraryPage(listOf(recording), listOf(source))
        dao.upsertLibraryPage(listOf(recording.copy(title = "Updated")), listOf(source.copy(streamRevision = "r2")))

        assertEquals(1, dao.recordingCount())
        assertEquals(1, dao.sourceCount("acc"))
        assertEquals("Updated", dao.observeRecordings().first().single().title)
    }
}
