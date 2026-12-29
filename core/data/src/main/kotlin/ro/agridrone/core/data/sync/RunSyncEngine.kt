package ro.agridrone.core.data.sync

import androidx.room.withTransaction
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import ro.agridrone.core.data.api.DroneApiClient
import ro.agridrone.core.data.api.DroneApiClientFactory
import ro.agridrone.core.data.api.generated.model.MissionRunUpdate
import ro.agridrone.core.data.api.generated.model.RunEventIn
import ro.agridrone.core.data.db.DroneDatabase
import ro.agridrone.core.data.db.MissionRunEntity
import ro.agridrone.core.data.db.RunEventOutboxEntity
import ro.agridrone.core.data.util.Iso8601
import ro.agridrone.core.model.MissionRunStatus

class RunSyncEngine(
    private val database: DroneDatabase,
    private val clientFactory: DroneApiClientFactory,
    private val baseUrl: String,
    private val bearerToken: String,
    private val batchSize: Int = DEFAULT_BATCH_SIZE,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    init {
        require(batchSize in 1..MAX_BATCH_SIZE) { "batchSize trebuie să fie între 1 și $MAX_BATCH_SIZE." }
    }

    suspend fun syncAll() {
        val client = clientFactory.create(baseUrl, bearerToken)
        database.missionRunDao().findRunsNeedingSync().forEach { run ->
            syncRun(run, client)
        }
    }

    private suspend fun syncRun(
        run: MissionRunEntity,
        client: DroneApiClient,
    ) {
        val outboxDao = database.runEventOutboxDao()
        val runDao = database.missionRunDao()

        val serverRunId =
            run.serverRunId ?: client.startMissionRun(run.missionId).runId.also { createdId ->
                database.withTransaction {
                    runDao.setServerRunId(run.localId, createdId)
                }
            }

        while (true) {
            val batch = outboxDao.getUnsent(run.localId, batchSize)
            if (batch.isEmpty()) {
                break
            }
            val response = client.sendRunEvents(serverRunId, batch.map { it.toRunEventIn() })
            if (response.total != batch.size) {
                error("Serverul a confirmat ${response.total} evenimente din ${batch.size}.")
            }
            val sentAt = nowMillis()
            val marked =
                database.withTransaction {
                    outboxDao.markSent(batch.map { it.eventId }, sentAt)
                }
            if (marked != batch.size) {
                error("Au fost marcate $marked evenimente din ${batch.size}.")
            }
        }

        val current = runDao.getById(run.localId) ?: return
        val status =
            MissionRunStatus.fromWire(current.status)
                ?: error("Status local necunoscut: ${current.status}")
        if (!status.isFinal || current.finalSyncedAt != null) {
            return
        }

        val syncedAt = nowMillis()
        client.finishMissionRun(
            serverRunId = serverRunId,
            status = status.toUpdateStatus(),
            lastPointIndex = current.lastPointIndex,
        )
        database.withTransaction {
            runDao.markFinalSynced(current.localId, syncedAt)
            if (status == MissionRunStatus.COMPLETED || status == MissionRunStatus.PARTIAL) {
                database.missionDao().markFlownSynced(current.missionId, syncedAt)
            }
        }
    }

    private fun RunEventOutboxEntity.toRunEventIn(): RunEventIn {
        val event =
            RunEventIn(
                eventId = eventId,
                type = type,
                filename = filename,
                pointIndex = pointIndex,
                timestamp = Iso8601.format(timestamp),
            )
        val details = detailsJson?.takeIf { it.isNotBlank() }
        if (details != null) {
            runCatching { Json.parseToJsonElement(details).jsonObject }
                .getOrNull()
                ?.forEach { (key, value) ->
                    if (key !in RESERVED_EVENT_FIELDS) {
                        event[key] = value
                    }
                }
        }
        return event
    }

    private fun MissionRunStatus.toUpdateStatus(): MissionRunUpdate.Status =
        when (this) {
            MissionRunStatus.COMPLETED -> MissionRunUpdate.Status.COMPLETED
            MissionRunStatus.ABORTED -> MissionRunUpdate.Status.ABORTED
            MissionRunStatus.PARTIAL -> MissionRunUpdate.Status.PARTIAL
            MissionRunStatus.IN_PROGRESS -> error("Run-ul nu este încheiat.")
        }

    companion object {
        const val DEFAULT_BATCH_SIZE = 200
        const val MAX_BATCH_SIZE = 200
        private val RESERVED_EVENT_FIELDS = setOf("event_id", "type", "timestamp", "point_index", "filename")
    }
}
