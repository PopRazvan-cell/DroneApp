package ro.agridrone.core.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "mission")
data class MissionEntity(
    @PrimaryKey val id: String,
    val name: String,
    val json: String,
    val sha256: String,
    val downloadedAt: Long,
    val flownSyncedAt: Long? = null,
)
