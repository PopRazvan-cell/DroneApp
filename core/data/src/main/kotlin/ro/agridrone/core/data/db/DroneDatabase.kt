package ro.agridrone.core.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        MissionEntity::class,
        MissionRunEntity::class,
        RunEventOutboxEntity::class,
        MissionRunSnapshotEntity::class,
    ],
    version = 2,
    exportSchema = false,
)
abstract class DroneDatabase : RoomDatabase() {
    abstract fun missionDao(): MissionDao

    abstract fun missionRunDao(): MissionRunDao

    abstract fun runEventOutboxDao(): RunEventOutboxDao

    abstract fun missionRunSnapshotDao(): MissionRunSnapshotDao

    companion object {
        private const val DATABASE_NAME = "droneapp.db"

        val MIGRATION_1_2: Migration =
            object : Migration(1, 2) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS `mission_run_snapshot` (
                            `localRunId` TEXT NOT NULL,
                            `missionId` TEXT NOT NULL,
                            `snapshotJson` TEXT NOT NULL,
                            `updatedAt` INTEGER NOT NULL,
                            PRIMARY KEY(`localRunId`),
                            FOREIGN KEY(`localRunId`) REFERENCES `mission_run`(`localId`)
                                ON UPDATE NO ACTION ON DELETE CASCADE
                        )
                        """.trimIndent(),
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_mission_run_snapshot_missionId` " +
                            "ON `mission_run_snapshot` (`missionId`)",
                    )
                }
            }

        @Volatile
        private var instance: DroneDatabase? = null

        fun getInstance(context: Context): DroneDatabase =
            instance
                ?: synchronized(this) {
                    instance
                        ?: Room
                            .databaseBuilder(
                                context.applicationContext,
                                DroneDatabase::class.java,
                                DATABASE_NAME,
                            ).addMigrations(MIGRATION_1_2)
                            .build()
                            .also { instance = it }
                }
    }
}
