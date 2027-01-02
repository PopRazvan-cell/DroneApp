@file:Suppress("LongParameterList")

package ro.agridrone.droneapp.flight

import ro.agridrone.core.mission.MissionPlan
import ro.agridrone.core.mission.executor.ExecutorState
import ro.agridrone.core.mission.safety.PilotConfirmations
import ro.agridrone.core.mission.safety.PreflightCheck
import ro.agridrone.drone.api.Telemetry

enum class FlightStage {
    PREFLIGHT,
    FLIGHT,
    SUMMARY,
}

enum class FlightOutcome {
    COMPLETED,
    PARTIAL,
    ABORTED,
}

enum class FlightAlertLevel {
    INFO,
    WARNING,
    CRITICAL,
}

data class FlightAlert(
    val id: Long,
    val level: FlightAlertLevel,
    val title: String,
    val message: String,
    val timestampMs: Long,
    val expiresAtMs: Long,
)

data class FlightSummary(
    val outcome: FlightOutcome,
    val photosTaken: Int,
    val missedPoints: Int,
    val durationMs: Long,
    val batteriesUsed: Int,
    val lastPointIndex: Int?,
    val finishedAtMs: Long,
)

data class FlightUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val mission: MissionPlan? = null,
    val stage: FlightStage = FlightStage.PREFLIGHT,
    val simulated: Boolean = false,
    val controllerConnected: Boolean = false,
    val controllerMessage: String? = null,
    val telemetry: Telemetry = Telemetry(),
    val pilotConfirmations: PilotConfirmations = PilotConfirmations(),
    val preflightChecks: List<PreflightCheck> = emptyList(),
    val canStartMission: Boolean = false,
    val executorState: ExecutorState = ExecutorState.IDLE,
    val totalPoints: Int = 0,
    val currentPointOrdinal: Int = 0,
    val completedPointIndices: Set<Int> = emptySet(),
    val missedPointIndices: Set<Int> = emptySet(),
    val currentBattery: Int = 1,
    val totalBatteries: Int = 1,
    val elapsedMs: Long = 0L,
    val distanceToHomeM: Double = 0.0,
    val alerts: List<FlightAlert> = emptyList(),
    val lastPhotoName: String? = null,
    val summary: FlightSummary? = null,
    val syncRequested: Boolean = false,
)

@Suppress("TooGenericExceptionCaught")
class CallbackMissionJournal(
    private val delegate: ro.agridrone.core.mission.executor.MissionRunJournal,
    private val onEvent: (ro.agridrone.core.mission.executor.JournalEvent) -> Unit,
) : ro.agridrone.core.mission.executor.MissionRunJournal {
    override suspend fun record(event: ro.agridrone.core.mission.executor.JournalEvent) {
        delegate.record(event)
        runCatching { onEvent(event) }
    }
}
