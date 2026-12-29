package ro.agridrone.core.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        MissionEntity::class,
        MissionRunEntity::class,
        RunEventOutboxEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class DroneDatabase : RoomDatabase() {
    abstract fun missionDao(): MissionDao

    abstract fun missionRunDao(): MissionRunDao

    abstract fun runEventOutboxDao(): RunEventOutboxDao

    companion object {
        private const val DATABASE_NAME = "droneapp.db"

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
                            ).build()
                            .also { instance = it }
                }
    }
}
