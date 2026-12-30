package ro.agridrone.core.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "mission_run_snapshot",
    foreignKeys = [
        ForeignKey(
            entity = MissionRunEntity::class,
            parentColumns = ["localId"],
            childColumns = ["localRunId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("missionId")],
)
data class MissionRunSnapshotEntity(
    @PrimaryKey val localRunId: String,
    val missionId: String,
    val snapshotJson: String,
    val updatedAt: Long,
)
