package app.resona.core.data

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [ProviderAccountEntity::class, RecordingEntity::class, ArtistEntity::class, AlbumEntity::class,
        TrackSourceEntity::class, PlaylistEntity::class, PlaylistEntryEntity::class, HistoryEventEntity::class,
        QueueEntryEntity::class, DownloadEntity::class, CacheEntryEntity::class, SyncCheckpointEntity::class,
        FavoriteEntity::class, OutboxEntity::class],
    version = 6,
    exportSchema = true,
)
abstract class ResonaDatabase : RoomDatabase() {
    abstract fun libraryDao(): LibraryDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `sync_checkpoints` (`accountId` TEXT NOT NULL, `resource` TEXT NOT NULL, `cursor` TEXT, `runId` TEXT, `state` TEXT NOT NULL, `updatedAtEpochMs` INTEGER NOT NULL, `lastError` TEXT, PRIMARY KEY(`accountId`, `resource`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `outbox` (`id` TEXT NOT NULL, `operationId` TEXT NOT NULL, `accountId` TEXT NOT NULL, `kind` TEXT NOT NULL, `payload` TEXT NOT NULL, `expectedRemoteRevision` TEXT, `resultingRemoteRevision` TEXT, `state` TEXT NOT NULL, `attemptCount` INTEGER NOT NULL, `nextAttemptAtEpochMs` INTEGER, `lastError` TEXT, PRIMARY KEY(`id`))")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_outbox_operationId` ON `outbox` (`operationId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_outbox_state` ON `outbox` (`state`)")
            }
        }

        /**
         * v4 adds `coverArtId` (artwork without persisting a credentialed URL) and `lastSeenRunId`
         * (staged deletion keyed on the sync run instead of an in-memory id list).
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `track_sources` ADD COLUMN `coverArtId` TEXT")
                db.execSQL("ALTER TABLE `track_sources` ADD COLUMN `lastSeenRunId` TEXT")
            }
        }

        /** v5 adds `addedAtEpochMs` so songs can be sorted by date added. Nullable: filled by the next sync. */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `track_sources` ADD COLUMN `addedAtEpochMs` INTEGER")
            }
        }

        /** v6 adds `mimeType` to `track_sources` (container-level; e.g. video/mp4). Nullable: filled by the next sync. */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `track_sources` ADD COLUMN `mimeType` TEXT")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `favorites` (`recordingId` TEXT NOT NULL, `accountId` TEXT NOT NULL, `remoteId` TEXT NOT NULL, `starred` INTEGER NOT NULL, `starredAtEpochMs` INTEGER NOT NULL, `pendingSync` INTEGER NOT NULL, PRIMARY KEY(`recordingId`))")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_favorites_pendingSync` ON `favorites` (`pendingSync`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_favorites_accountId_remoteId` ON `favorites` (`accountId`, `remoteId`)")
            }
        }
    }
}
