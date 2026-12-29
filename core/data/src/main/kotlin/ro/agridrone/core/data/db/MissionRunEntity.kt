package ro.agridrone.core.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "mission_run",
    foreignKeys = [
        ForeignKey(
            entity = MissionEntity::class,
            parentColumns = ["id"],
            childColumns = ["missionId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index("missionId"),
        Index(value = ["serverRunId"], unique = true),
        Index("finalSyncedAt"),
    ],
)
data class MissionRunEntity(
    @PrimaryKey val localId: String,
    val missionId: String,
    val status: String,
    val lastPointIndex: Int? = null,
    val serverRunId: String? = null,
    val startedAt: Long,
    val finishedAt: Long? = null,
    val finalSyncedAt: Long? = null,
)
