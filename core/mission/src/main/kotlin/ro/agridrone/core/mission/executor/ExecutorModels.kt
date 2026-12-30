@file:Suppress("LongParameterList")

package ro.agridrone.core.mission.executor

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import ro.agridrone.core.model.RunEventType
import ro.agridrone.drone.api.VelocityCommand

@Serializable
enum class ExecutorState {
    IDLE,
    PREFLIGHT,
    READY,
    TAKEOFF,
    CLIMB,
    GOTO_POINT,
    CAPTURE,
    PAUSED,
    RTH,
    LANDING,
    BATTERY_SWAP,
    DONE,
    ABORTED,
}

@Serializable
enum class RthReason {
    MISSION_COMPLETE,
    BATTERY_SWAP,
    PILOT_RTH,
    ABORT,
    SAFETY,
}

@Serializable
enum class PauseReason {
    PILOT,
    SAFETY,
}

enum class RunOutcome {
    COMPLETED,
    PARTIAL,
    ABORTED,
}

@Serializable
data class ExecutorSnapshot(
    val schemaVersion: Int = SCHEMA_VERSION,
    val missionId: String,
    val localRunId: String,
    val state: ExecutorState,
    val nextPointIndex: Int,
    val lastConfirmedPointIndex: Int? = null,
    val missedPointIndices: List<Int> = emptyList(),
    val resumePointIndex: Int = 0,
    val rthReason: RthReason? = null,
    val pausedFromState: ExecutorState? = null,
    val pauseReason: PauseReason? = null,
    val captureAttempt: Int = 0,
    val lastStartedLeg: Int? = null,
    val updatedAtMs: Long = 0L,
) {
    companion object {
        const val SCHEMA_VERSION = 1
    }
}

object ExecutorSnapshotCodec {
    private val json =
        Json {
            encodeDefaults = true
            ignoreUnknownKeys = true
        }

    fun encode(snapshot: ExecutorSnapshot): String = json.encodeToString(ExecutorSnapshot.serializer(), snapshot)

    fun decode(raw: String): ExecutorSnapshot = json.decodeFromString(ExecutorSnapshot.serializer(), raw)
}

data class JournalEvent(
    val type: RunEventType,
    val timestampMs: Long,
    val pointIndex: Int? = null,
    val filename: String? = null,
    val details: Map<String, String> = emptyMap(),
)

interface MissionRunJournal {
    suspend fun record(event: JournalEvent)
}

interface ExecutorSnapshotStore {
    suspend fun save(snapshot: ExecutorSnapshot)

    suspend fun load(localRunId: String): ExecutorSnapshot?

    suspend fun findForMission(missionId: String): ExecutorSnapshot?
}

data class StateTransition(
    val from: ExecutorState,
    val to: ExecutorState,
    val timestampMs: Long,
)

data class ExecutorConfig(
    val controlPeriodMs: Long = 100L,
    val positionFilterAlpha: Double = 0.25,
    val kpHorizontal: Double = 0.8,
    val kiHorizontal: Double = 0.20,
    val kdVelocity: Double = 1.4,
    val kpVertical: Double = 0.8,
    val kiVertical: Double = 0.15,
    val kpYaw: Double = 1.5,
    val maxYawRateDegS: Double = 45.0,
    val approachBrakeMs2: Double = 1.5,
    val maxHorizontalSpeedMs: Double = 10.0,
    val maxVerticalSpeedMs: Double = 4.0,
    val hoverArrivalRadiusM: Double = 1.5,
    val hoverArrivalSpeedMs: Double = 0.5,
    val flyThroughRadiusM: Double = 2.0,
    val flyThroughMaxSpeedMs: Double = 1.0,
    val stabilizationMs: Long = 1_000L,
    val climbAltitudeToleranceM: Double = 0.5,
    val climbSpeedToleranceMs: Double = 0.3,
    val climbStableMs: Long = 300L,
    val maxPhotoRetries: Int = 2,
    val maxMissionAltitudeM: Double = 120.0,
    val integralDeadbandM: Double = 0.05,
)

object ExecutorStateMachine {
    private val allowedTransitions: Map<ExecutorState, Set<ExecutorState>> =
        mapOf(
            ExecutorState.IDLE to setOf(ExecutorState.PREFLIGHT, ExecutorState.ABORTED),
            ExecutorState.PREFLIGHT to setOf(ExecutorState.READY, ExecutorState.ABORTED),
            ExecutorState.READY to setOf(ExecutorState.TAKEOFF, ExecutorState.ABORTED),
            ExecutorState.TAKEOFF to
                setOf(
                    ExecutorState.CLIMB,
                    ExecutorState.PAUSED,
                    ExecutorState.RTH,
                    ExecutorState.ABORTED,
                ),
            ExecutorState.CLIMB to
                setOf(
                    ExecutorState.GOTO_POINT,
                    ExecutorState.PAUSED,
                    ExecutorState.RTH,
                    ExecutorState.ABORTED,
                ),
            ExecutorState.GOTO_POINT to
                setOf(
                    ExecutorState.CAPTURE,
                    ExecutorState.PAUSED,
                    ExecutorState.RTH,
                    ExecutorState.ABORTED,
                ),
            ExecutorState.CAPTURE to
                setOf(
                    ExecutorState.GOTO_POINT,
                    ExecutorState.CAPTURE,
                    ExecutorState.PAUSED,
                    ExecutorState.RTH,
                    ExecutorState.ABORTED,
                ),
            ExecutorState.PAUSED to
                setOf(
                    ExecutorState.TAKEOFF,
                    ExecutorState.CLIMB,
                    ExecutorState.GOTO_POINT,
                    ExecutorState.CAPTURE,
                    ExecutorState.RTH,
                    ExecutorState.ABORTED,
                ),
            ExecutorState.RTH to setOf(ExecutorState.LANDING, ExecutorState.ABORTED),
            ExecutorState.LANDING to
                setOf(
                    ExecutorState.DONE,
                    ExecutorState.BATTERY_SWAP,
                    ExecutorState.ABORTED,
                ),
            ExecutorState.BATTERY_SWAP to setOf(ExecutorState.PREFLIGHT, ExecutorState.ABORTED),
            ExecutorState.DONE to emptySet(),
            ExecutorState.ABORTED to emptySet(),
        )

    fun allowedNextStates(state: ExecutorState): Set<ExecutorState> = allowedTransitions[state].orEmpty()

    fun canTransition(
        from: ExecutorState,
        to: ExecutorState,
    ): Boolean =
        if (from == to) {
            from == ExecutorState.CAPTURE || from == ExecutorState.PAUSED
        } else {
            to in allowedNextStates(from)
        }

    fun isTerminal(state: ExecutorState): Boolean = state == ExecutorState.DONE || state == ExecutorState.ABORTED
}

data class PositionControlOutput(
    val command: VelocityCommand,
    val horizontalErrorM: Double,
    val verticalErrorM: Double,
)
