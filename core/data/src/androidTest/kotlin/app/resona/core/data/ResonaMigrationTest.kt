package app.resona.core.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ResonaMigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        ResonaDatabase::class.java,
    )

    @Test fun migrate1To2PreservesLibraryAndAddsSyncState() {
        helper.createDatabase(NAME, 1).apply {
            execSQL("INSERT INTO recordings (id,title,durationMs,year,language,musicBrainzRecordingId,isrc) VALUES ('keep','தமிழ் 🎵',1000,NULL,NULL,NULL,NULL)")
            close()
        }

        helper.runMigrationsAndValidate(NAME, 2, true, ResonaDatabase.MIGRATION_1_2).apply {
            query("SELECT title FROM recordings WHERE id='keep'").use {
                it.moveToFirst()
                assertEquals("தமிழ் 🎵", it.getString(0))
            }
            execSQL("INSERT INTO sync_checkpoints (accountId,resource,cursor,runId,state,updatedAtEpochMs,lastError) VALUES ('account','tracks',NULL,NULL,'Idle',1,NULL)")
            close()
        }
    }

    @Test fun migrate2To3PreservesLibraryAndAddsFavorites() {
        helper.createDatabase(NAME, 2).apply {
            execSQL("INSERT INTO recordings (id,title,durationMs,year,language,musicBrainzRecordingId,isrc) VALUES ('keep','Kept',1000,NULL,NULL,NULL,NULL)")
            close()
        }
        helper.runMigrationsAndValidate(NAME, 3, true, ResonaDatabase.MIGRATION_2_3).apply {
            query("SELECT title FROM recordings WHERE id='keep'").use {
                it.moveToFirst()
                assertEquals("Kept", it.getString(0))
            }
            execSQL("INSERT INTO favorites (recordingId,accountId,remoteId,starred,starredAtEpochMs,pendingSync) VALUES ('keep','acc','song-1',1,10,1)")
            query("SELECT starred FROM favorites WHERE recordingId='keep'").use {
                it.moveToFirst()
                assertEquals(1, it.getInt(0))
            }
            close()
        }
    }

    @Test fun migrate3To4KeepsSourcesAndAddsArtworkAndRunColumns() {
        helper.createDatabase(NAME, 3).apply {
            execSQL("INSERT INTO provider_accounts (id,providerId,displayName,credentialHandle,lastSuccessfulSyncEpochMs) VALUES ('acc','opensubsonic','Home','subsonic:acc',NULL)")
            execSQL("INSERT INTO recordings (id,title,durationMs,year,language,musicBrainzRecordingId,isrc) VALUES ('rec','Kept',1000,NULL,NULL,NULL,NULL)")
            execSQL("INSERT INTO track_sources (accountId,remoteId,recordingId,albumId,artistId,discNumber,trackNumber,codec,streamRevision,available) VALUES ('acc','song-1','rec',NULL,NULL,NULL,NULL,NULL,NULL,1)")
            close()
        }

        helper.runMigrationsAndValidate(NAME, 4, true, ResonaDatabase.MIGRATION_3_4).apply {
            // Existing rows survive and default to "artwork unknown, never seen by a run".
            query("SELECT coverArtId, lastSeenRunId, available FROM track_sources WHERE remoteId='song-1'").use {
                it.moveToFirst()
                assertTrue(it.isNull(0))
                assertTrue(it.isNull(1))
                assertEquals(1, it.getInt(2))
            }
            // A pre-v4 row has no run id, so the first completed scan that misses it stages it away.
            execSQL("UPDATE track_sources SET available = 0 WHERE accountId='acc' AND (lastSeenRunId IS NULL OR lastSeenRunId != 'run-1')")
            query("SELECT available FROM track_sources WHERE remoteId='song-1'").use {
                it.moveToFirst()
                assertEquals(0, it.getInt(0))
            }
            close()
        }
    }

    @Test fun migrate4To5KeepsSourcesAndAddsDateAdded() {
        helper.createDatabase(NAME, 4).apply {
            execSQL("INSERT INTO provider_accounts (id,providerId,displayName,credentialHandle,lastSuccessfulSyncEpochMs) VALUES ('acc','jellyfin','Home','jellyfin:acc',NULL)")
            execSQL("INSERT INTO recordings (id,title,durationMs,year,language,musicBrainzRecordingId,isrc) VALUES ('rec','Kept',1000,NULL,NULL,NULL,NULL)")
            execSQL("INSERT INTO track_sources (accountId,remoteId,recordingId,albumId,artistId,discNumber,trackNumber,codec,streamRevision,available,coverArtId,lastSeenRunId) VALUES ('acc','song-1','rec',NULL,NULL,NULL,NULL,NULL,NULL,1,'art-1','run-1')")
            close()
        }

        helper.runMigrationsAndValidate(NAME, 5, true, ResonaDatabase.MIGRATION_4_5).apply {
            // Existing rows keep every value; the date is unknown until the next sync fills it.
            query("SELECT coverArtId, lastSeenRunId, available, addedAtEpochMs FROM track_sources WHERE remoteId='song-1'").use {
                it.moveToFirst()
                assertEquals("art-1", it.getString(0))
                assertEquals("run-1", it.getString(1))
                assertEquals(1, it.getInt(2))
                assertTrue(it.isNull(3))
            }
            execSQL("UPDATE track_sources SET addedAtEpochMs = 1714566896000 WHERE remoteId='song-1'")
            close()
        }
    }

    @Test fun migrate5To6KeepsSourcesAndAddsMimeType() {
        helper.createDatabase(NAME, 5).apply {
            execSQL("INSERT INTO provider_accounts (id,providerId,displayName,credentialHandle) VALUES ('acc','resona_server','Home','resona_server:acc')")
            execSQL("INSERT INTO recordings (id,title,durationMs,year,language,musicBrainzRecordingId,isrc) VALUES ('rec','Kept',1000,NULL,NULL,NULL,NULL)")
            execSQL("INSERT INTO track_sources (accountId,remoteId,recordingId,albumId,artistId,discNumber,trackNumber,codec,streamRevision,available,coverArtId,lastSeenRunId,addedAtEpochMs) VALUES ('acc','song-1','rec',NULL,NULL,NULL,NULL,NULL,NULL,1,'art-1','run-1',1714566896000)")
            close()
        }
        helper.runMigrationsAndValidate(NAME, 6, true, ResonaDatabase.MIGRATION_5_6).apply {
            // Existing rows keep every value; mimeType is unknown until the next sync fills it.
            query("SELECT coverArtId, lastSeenRunId, available, addedAtEpochMs, mimeType FROM track_sources WHERE remoteId='song-1'").use {
                it.moveToFirst()
                assertEquals("art-1", it.getString(0))
                assertEquals("run-1", it.getString(1))
                assertEquals(1, it.getInt(2))
                assertEquals(1714566896000L, it.getLong(3))
                assertTrue(it.isNull(4))
            }
            execSQL("UPDATE track_sources SET mimeType = 'video/mp4' WHERE remoteId='song-1'")
            query("SELECT mimeType FROM track_sources WHERE remoteId='song-1'").use {
                it.moveToFirst()
                assertEquals("video/mp4", it.getString(0))
            }
            close()
        }
    }

    @Test fun fullMigrationChainFrom1To6() {
        helper.createDatabase(NAME, 1).apply { close() }
        helper.runMigrationsAndValidate(
            NAME, 6, true,
            ResonaDatabase.MIGRATION_1_2,
            ResonaDatabase.MIGRATION_2_3,
            ResonaDatabase.MIGRATION_3_4,
            ResonaDatabase.MIGRATION_4_5,
            ResonaDatabase.MIGRATION_5_6,
        ).close()
    }

    private companion object { const val NAME = "migration-test" }
}
