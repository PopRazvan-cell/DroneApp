package ro.agridrone.core.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "run_event_outbox",
    foreignKeys = [
        ForeignKey(
            entity = MissionRunEntity::class,
            parentColumns = ["localId"],
            childColumns = ["localRunId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index("localRunId"),
        Index(value = ["eventId"], unique = true),
        Index("sentAt"),
    ],
)
data class RunEventOutboxEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val eventId: String,
    val localRunId: String,
    val type: String,
    val timestamp: Long,
    val pointIndex: Int? = null,
    val filename: String? = null,
    val detailsJson: String? = null,
    val sentAt: Long? = null,
)
