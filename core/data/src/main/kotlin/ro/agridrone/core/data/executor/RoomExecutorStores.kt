package ro.agridrone.core.data.executor

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import ro.agridrone.core.data.db.DroneDatabase
import ro.agridrone.core.data.db.MissionRunSnapshotEntity
import ro.agridrone.core.data.repository.NewRunEvent
import ro.agridrone.core.data.repository.RunRepository
import ro.agridrone.core.mission.executor.ExecutorSnapshot
import ro.agridrone.core.mission.executor.ExecutorSnapshotCodec
import ro.agridrone.core.mission.executor.ExecutorSnapshotStore
import ro.agridrone.core.mission.executor.JournalEvent
import ro.agridrone.core.mission.executor.MissionRunJournal

class RoomExecutorSnapshotStore(
    private val database: DroneDatabase,
) : ExecutorSnapshotStore {
    private val dao = database.missionRunSnapshotDao()

    override suspend fun save(snapshot: ExecutorSnapshot) {
        dao.upsert(
            MissionRunSnapshotEntity(
                localRunId = snapshot.localRunId,
                missionId = snapshot.missionId,
                snapshotJson = ExecutorSnapshotCodec.encode(snapshot),
                updatedAt = snapshot.updatedAtMs,
            ),
        )
    }

    override suspend fun load(localRunId: String): ExecutorSnapshot? =
        dao.getByRunId(localRunId)?.let { entity ->
            ExecutorSnapshotCodec.decode(entity.snapshotJson)
        }

    override suspend fun findForMission(missionId: String): ExecutorSnapshot? =
        dao.findForMission(missionId)?.let { entity ->
            ExecutorSnapshotCodec.decode(entity.snapshotJson)
        }
}

class RunRepositoryMissionJournal(
    private val repository: RunRepository,
    private val localRunId: String,
) : MissionRunJournal {
    override suspend fun record(event: JournalEvent) {
        repository.appendEvent(
            localRunId = localRunId,
            event =
                NewRunEvent(
                    type = event.type,
                    timestamp = event.timestampMs,
                    pointIndex = event.pointIndex,
                    filename = event.filename,
                    detailsJson = encodeDetails(event.details),
                ),
        )
    }

    private fun encodeDetails(details: Map<String, String>): String? {
        if (details.isEmpty()) {
            return null
        }
        return JsonObject(details.mapValues { (_, value) -> JsonPrimitive(value) }).toString()
    }
}
