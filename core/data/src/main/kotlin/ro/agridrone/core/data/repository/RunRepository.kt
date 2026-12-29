package ro.agridrone.core.data.repository

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import ro.agridrone.core.data.db.DroneDatabase
import ro.agridrone.core.data.db.MissionEntity
import ro.agridrone.core.data.db.MissionRunEntity
import ro.agridrone.core.data.db.RunEventOutboxEntity
import ro.agridrone.core.data.util.UuidV7
import ro.agridrone.core.model.MissionRunStatus
import ro.agridrone.core.model.RunEventType
import java.util.concurrent.TimeUnit

class RunRepository(
    private val database: DroneDatabase,
    private val onOutboxChanged: () -> Unit = {},
) {
    private val missionDao = database.missionDao()
    private val runDao = database.missionRunDao()
    private val outboxDao = database.runEventOutboxDao()

    fun observeMissions(): Flow<List<MissionEntity>> = missionDao.observeAll()

    fun observeRuns(missionId: String): Flow<List<MissionRunEntity>> = runDao.observeForMission(missionId)

    fun observeOutbox(localRunId: String): Flow<List<RunEventOutboxEntity>> = outboxDao.observeForRun(localRunId)

    suspend fun saveMission(mission: MissionEntity) {
        missionDao.upsert(mission)
    }

    suspend fun createRun(
        missionId: String,
        startedAt: Long = System.currentTimeMillis(),
    ): String {
        val localId = UuidV7.next(startedAt)
        runDao.insert(
            MissionRunEntity(
                localId = localId,
                missionId = missionId,
                status = MissionRunStatus.IN_PROGRESS.wire,
                startedAt = startedAt,
            ),
        )
        return localId
    }

    suspend fun appendEvent(
        localRunId: String,
        event: NewRunEvent,
    ): String {
        database.withTransaction {
            outboxDao.insert(
                RunEventOutboxEntity(
                    eventId = event.eventId,
                    localRunId = localRunId,
                    type = event.type.wire,
                    timestamp = event.timestamp,
                    pointIndex = event.pointIndex,
                    filename = event.filename,
                    detailsJson = event.detailsJson,
                ),
            )
            if (event.type == RunEventType.PHOTO_TAKEN && event.pointIndex != null) {
                runDao.updateLastPointIfGreater(localRunId, event.pointIndex)
            }
        }
        onOutboxChanged()
        return event.eventId
    }

    suspend fun appendEvent(
        localRunId: String,
        type: RunEventType,
        timestamp: Long = System.currentTimeMillis(),
        pointIndex: Int? = null,
        filename: String? = null,
    ): String =
        appendEvent(
            localRunId = localRunId,
            event =
                NewRunEvent(
                    type = type,
                    timestamp = timestamp,
                    pointIndex = pointIndex,
                    filename = filename,
                ),
        )

    suspend fun appendEvents(
        localRunId: String,
        events: List<NewRunEvent>,
    ) {
        if (events.isEmpty()) {
            return
        }
        database.withTransaction {
            events.forEach { event ->
                outboxDao.insert(
                    RunEventOutboxEntity(
                        eventId = event.eventId,
                        localRunId = localRunId,
                        type = event.type.wire,
                        timestamp = event.timestamp,
                        pointIndex = event.pointIndex,
                        filename = event.filename,
                        detailsJson = event.detailsJson,
                    ),
                )
            }
            events
                .filter { it.type == RunEventType.PHOTO_TAKEN && it.pointIndex != null }
                .maxOfOrNull { it.pointIndex ?: 0 }
                ?.let { runDao.updateLastPointIfGreater(localRunId, it) }
        }
        onOutboxChanged()
    }

    suspend fun finishRun(
        localRunId: String,
        status: MissionRunStatus,
        lastPointIndex: Int? = null,
        finishedAt: Long = System.currentTimeMillis(),
    ) {
        require(status.isFinal) { "Un run poate fi încheiat doar cu completed, aborted sau partial." }
        runDao.finish(
            localId = localRunId,
            status = status.wire,
            finishedAt = finishedAt,
            lastPointIndex = lastPointIndex,
        )
        onOutboxChanged()
    }

    suspend fun purgeExpired(
        nowMillis: Long = System.currentTimeMillis(),
        retentionDays: Long = DEFAULT_RETENTION_DAYS,
    ) {
        require(retentionDays >= 0) { "Retenția nu poate fi negativă." }
        val cutoff = nowMillis - TimeUnit.DAYS.toMillis(retentionDays)
        database.withTransaction {
            outboxDao.deleteForSyncedRunsBefore(cutoff)
            runDao.deleteSyncedBefore(cutoff)
            missionDao.deleteFlownSyncedBefore(cutoff)
        }
    }

    companion object {
        const val DEFAULT_RETENTION_DAYS = 90L
    }
}
