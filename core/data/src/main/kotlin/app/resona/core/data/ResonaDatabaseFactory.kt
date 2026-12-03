package app.resona.core.data

import android.content.Context
import androidx.room.Room

object ResonaDatabaseFactory {
    fun create(context: Context): ResonaDatabase = Room.databaseBuilder(
        context.applicationContext,
        ResonaDatabase::class.java,
        "resona-library.db",
    ).addMigrations(
        ResonaDatabase.MIGRATION_1_2,
        ResonaDatabase.MIGRATION_2_3,
        ResonaDatabase.MIGRATION_3_4,
        ResonaDatabase.MIGRATION_4_5,
        ResonaDatabase.MIGRATION_5_6,
    ).build()
}
