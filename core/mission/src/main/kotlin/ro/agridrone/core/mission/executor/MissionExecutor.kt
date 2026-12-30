@file:Suppress(
    "ComplexCondition",
    "CyclomaticComplexMethod",
    "LargeClass",
    "LongMethod",
    "LongParameterList",
    "MagicNumber",
    "NestedBlockDepth",
    "ReturnCount",
    "TooManyFunctions",
)

package ro.agridrone.core.mission.executor

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import ro.agridrone.core.mission.MissionLeg
import ro.agridrone.core.mission.MissionPlan
import ro.agridrone.core.mission.PhotoPoint
import ro.agridrone.core.mission.safety.PreflightReport
import ro.agridrone.core.model.RunEventType
import ro.agridrone.drone.api.DroneController
import ro.agridrone.drone.api.Telemetry
import ro.agridrone.drone.api.VelocityCommand
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

class MissionExecutor(
    private val mission: MissionPlan,
    private val controller: DroneController,
    private val localRunId: String,
    private val journal: MissionRunJournal,
    private val snapshotStore: ExecutorSnapshotStore? = null,
    private val config: ExecutorConfig = ExecutorConfig(),
    restoredSnapshot: ExecutorSnapshot? = null,
    private val preflightGate: (() -> PreflightReport)? = null,
) {
    private val points: List<PhotoPoint> = mission.photoPoints.sortedBy { it.index }
    private val pointByIndex: Map<Int, PhotoPoint> = points.associateBy { it.index }
    private val effectiveAltitudeM: Double =
        minOf(mission.altitudeM, mission.limits.maxAltitudeM, config.maxMissionAltitudeM)

    private val restored = restoredSnapshot
    private val _state =
        MutableStateFlow(
            if (restored != null) ExecutorState.PREFLIGHT else ExecutorState.IDLE,
        )
    val stateFlow: StateFlow<ExecutorState> = _state.asStateFlow()
    private var state: ExecutorState = _state.value

    private val transitions = mutableListOf<StateTransition>()
    private val inputQueue = ArrayDeque<ExecutorInput>()

    private var nextPointIndex: Int = restored?.nextPointIndex ?: points.firstOrNull()?.index ?: 0
    private var lastConfirmedPointIndex: Int? = restored?.lastConfirmedPointIndex
    private val missedPointIndices: MutableSet<Int> = restored?.missedPointIndices?.toMutableSet() ?: mutableSetOf()
    private var resumePointIndex: Int = restored?.resumePointIndex ?: nextPointIndex
    private var rthReason: RthReason? = restored?.rthReason
    private var pausedFromState: ExecutorState? = restored?.pausedFromState
    private var pauseReason: PauseReason? = restored?.pauseReason
    private var captureAttempt: Int = restored?.captureAttempt ?: 0
    private var lastStartedLeg: Int? = restored?.lastStartedLeg

    private var lastTickMs: Long? = null
    private var captureStableSinceMs: Long? = null
    private var climbStableSinceMs: Long? = null
    private var takeoffStarted = false
    private var runStarted = restored != null
    private var finishedRun = false
    private var lastPreflightBlockSignature: String? = null
    private var requestedResumePointIndex: Int? = null

    private var homeLatitude: Double = 0.0
    private var homeLongitude: Double = 0.0
    private var positionController: PositionController? = null
    private var lastSentCommand: VelocityCommand = VelocityCommand.ZERO

    init {
        if (restored != null) {
            require(restored.missionId == mission.missionId) {
                "Snapshot-ul aparține altei misiuni (${restored.missionId} != ${mission.missionId})."
            }
            require(!ExecutorStateMachine.isTerminal(restored.state)) {
                "Nu se poate relua o misiune deja încheiată (${restored.state})."
            }
        }
    }

    fun start() {
        enqueue(ExecutorInput.START)
    }

    fun confirmTakeoff() {
        enqueue(ExecutorInput.CONFIRM_TAKEOFF)
    }

    fun pause() {
        enqueue(ExecutorInput.PAUSE_PILOT)
    }

    fun resume() {
        enqueue(ExecutorInput.RESUME)
    }

    fun returnToHome() {
        enqueue(ExecutorInput.PILOT_RTH)
    }

    fun abort() {
        enqueue(ExecutorInput.ABORT)
    }

    fun confirmBatterySwap() {
        enqueue(ExecutorInput.CONFIRM_BATTERY_SWAP)
    }

    fun safetyPause() {
        enqueue(ExecutorInput.SAFETY_PAUSE)
    }

    fun safetyRth() {
        enqueue(ExecutorInput.SAFETY_RTH)
    }

    fun safetyBatterySwap(resumePointIndex: Int? = null) {
        requestedResumePointIndex = resumePointIndex
        enqueue(ExecutorInput.SAFETY_BATTERY_SWAP)
    }

    fun currentState(): ExecutorState = state

    fun isTerminal(): Boolean = ExecutorStateMachine.isTerminal(state)

    fun currentSnapshot(nowMs: Long = lastTickMs ?: controller.telemetry.value.timestampMs): ExecutorSnapshot {
        return buildSnapshot(nowMs)
    }

    fun transitionHistory(): List<StateTransition> = transitions.toList()

    /**
     * Reemite ultima comandă de viteză în timpul unei operațiuni suspendate (ex. shootPhoto),
     * ca fluxul Virtual Stick să rămână continuu la 10 Hz.
     */
    fun heartbeat() {
        if (state in CONTROL_STATES && controller.telemetry.value.isVirtualStickEnabled) {
            controller.sendVelocity(lastSentCommand)
        }
    }

    suspend fun tick(nowMs: Long = defaultNowMs()) {
        if (ExecutorStateMachine.isTerminal(state)) {
            return
        }
        val previousTick = lastTickMs
        val dtMs =
            if (previousTick == null) {
                config.controlPeriodMs
            } else {
                (nowMs - previousTick).coerceIn(0L, MAX_TICK_GAP_MS)
            }
        lastTickMs = nowMs

        processInputs(nowMs)
        if (ExecutorStateMachine.isTerminal(state)) {
            return
        }
        when (state) {
            ExecutorState.PREFLIGHT -> runPreflight(nowMs)
            ExecutorState.TAKEOFF -> runTakeoff(nowMs)
            ExecutorState.CLIMB -> handleClimb(nowMs, dtMs)
            ExecutorState.GOTO_POINT -> handleGotoPoint(nowMs, dtMs)
            ExecutorState.CAPTURE -> handleCapture(nowMs, dtMs)
            ExecutorState.RTH -> handleRth(nowMs)
            ExecutorState.LANDING -> handleLanding(nowMs)
            else -> Unit
        }
    }

    private fun enqueue(input: ExecutorInput) {
        if (!ExecutorStateMachine.isTerminal(state)) {
            inputQueue += input
        }
    }

    private suspend fun processInputs(nowMs: Long) {
        while (inputQueue.isNotEmpty()) {
            when (inputQueue.removeFirst()) {
                ExecutorInput.START -> handleStart(nowMs)
                ExecutorInput.CONFIRM_TAKEOFF -> handleConfirmTakeoff(nowMs)
                ExecutorInput.PAUSE_PILOT -> handlePause(PauseReason.PILOT, nowMs)
                ExecutorInput.RESUME -> handleResume(nowMs)
                ExecutorInput.PILOT_RTH -> handlePilotRth(nowMs)
                ExecutorInput.ABORT -> handleAbort(nowMs)
                ExecutorInput.CONFIRM_BATTERY_SWAP -> handleBatterySwapConfirmed(nowMs)
                ExecutorInput.SAFETY_PAUSE -> handlePause(PauseReason.SAFETY, nowMs)
                ExecutorInput.SAFETY_RTH -> handleSafetyRth(nowMs)
                ExecutorInput.SAFETY_BATTERY_SWAP -> handleSafetyBatterySwap(nowMs)
            }
        }
    }

    private suspend fun handleStart(nowMs: Long) {
        if (state != ExecutorState.IDLE) {
            return
        }
        transitionTo(ExecutorState.PREFLIGHT, nowMs)
        runStarted = true
        journal.record(
            JournalEvent(
                type = RunEventType.RUN_STARTED,
                timestampMs = nowMs,
                details = mapOf("mission_id" to mission.missionId),
            ),
        )
        saveSnapshot(nowMs)
    }

    private suspend fun runPreflight(nowMs: Long) {
        val gate = preflightGate
        if (gate != null) {
            val report = gate()
            if (!report.passed) {
                val signature = report.failed.joinToString("|") { it.id.name }
                if (signature != lastPreflightBlockSignature) {
                    lastPreflightBlockSignature = signature
                    journal.record(
                        JournalEvent(
                            type = RunEventType.ERROR,
                            timestampMs = nowMs,
                            details =
                                mapOf(
                                    "code" to "preflight_blocked",
                                    "messages" to report.failureSummary,
                                ),
                        ),
                    )
                }
                return
            }
            lastPreflightBlockSignature = null
        }
        val telemetry = controller.telemetry.value
        val failure =
            when {
                !telemetry.isConnected -> "Drona nu este conectată."
                points.isEmpty() -> "Misiunea nu are puncte foto."
                else -> null
            }
        if (failure != null) {
            journal.record(
                JournalEvent(
                    type = RunEventType.ERROR,
                    timestampMs = nowMs,
                    details = mapOf("code" to "preflight_failed", "message" to failure),
                ),
            )
            finishTerminal(ExecutorState.ABORTED, RunOutcome.ABORTED, nowMs)
            return
        }
        journal.record(JournalEvent(RunEventType.PREFLIGHT_PASSED, nowMs))
        transitionTo(ExecutorState.READY, nowMs)
        saveSnapshot(nowMs)
    }

    private suspend fun handleConfirmTakeoff(nowMs: Long) {
        if (state != ExecutorState.READY) {
            return
        }
        takeoffStarted = false
        journal.record(JournalEvent(RunEventType.TAKEOFF, nowMs))
        transitionTo(ExecutorState.TAKEOFF, nowMs)
        saveSnapshot(nowMs)
    }

    private suspend fun runTakeoff(nowMs: Long) {
        if (takeoffStarted) {
            return
        }
        takeoffStarted = true
        val result = controller.takeOff()
        if (result.isSuccess) {
            climbStableSinceMs = null
            transitionTo(ExecutorState.CLIMB, nowMs)
            saveSnapshot(nowMs)
        } else {
            journal.record(
                JournalEvent(
                    type = RunEventType.ERROR,
                    timestampMs = nowMs,
                    details =
                        mapOf(
                            "code" to "takeoff_failed",
                            "message" to (result.exceptionOrNull()?.message ?: "unknown"),
                        ),
                ),
            )
            finishTerminal(ExecutorState.ABORTED, RunOutcome.ABORTED, nowMs)
        }
    }

    private suspend fun handleClimb(
        nowMs: Long,
        dtMs: Long,
    ) {
        if (batteryBelowThreshold()) {
            triggerBatterySwapRth(nowMs)
            return
        }
        if (!ensurePositionController() || !ensureVirtualStickEnabled(nowMs)) {
            return
        }
        val controllerState = positionController ?: return
        val telemetry = controller.telemetry.value
        val targetPoint = pointByIndex[nextPointIndex]
        val heading = targetPoint?.let { desiredHeadingForPoint(it) }
        val output =
            controllerState.update(
                telemetry = telemetry,
                targetLatitude = homeLatitude,
                targetLongitude = homeLongitude,
                targetAltitudeM = effectiveAltitudeM,
                maxHorizontalSpeedMs = maxHorizontalSpeedMs(),
                desiredHeadingDeg = heading,
                dtMs = dtMs,
            )
        sendControl(output.command)
        val altitudeStable =
            abs(output.verticalErrorM) <= config.climbAltitudeToleranceM &&
                abs(telemetry.velocityDownMs) <= config.climbSpeedToleranceMs
        if (altitudeStable) {
            val stableSince = climbStableSinceMs ?: nowMs.also { climbStableSinceMs = it }
            if (nowMs - stableSince >= config.climbStableMs) {
                climbStableSinceMs = null
                val nextPoint = pointByIndex[nextPointIndex]
                if (nextPoint == null) {
                    enterRth(RthReason.MISSION_COMPLETE, nowMs)
                } else {
                    startGotoPoint(nextPoint, nowMs)
                }
            }
        } else {
            climbStableSinceMs = null
        }
    }

    private suspend fun handleGotoPoint(
        nowMs: Long,
        dtMs: Long,
    ) {
        val point = pointByIndex[nextPointIndex]
        if (point == null) {
            enterRth(RthReason.MISSION_COMPLETE, nowMs)
            return
        }
        if (batteryBelowThreshold()) {
            triggerBatterySwapRth(nowMs)
            return
        }
        if (!ensurePositionController() || !ensureVirtualStickEnabled(nowMs)) {
            return
        }
        val controllerState = positionController ?: return
        val telemetry = controller.telemetry.value
        val output =
            controllerState.update(
                telemetry = telemetry,
                targetLatitude = point.lat,
                targetLongitude = point.lon,
                targetAltitudeM = effectiveAltitudeM,
                maxHorizontalSpeedMs = maxHorizontalSpeedMs(),
                desiredHeadingDeg = desiredHeadingForPoint(point),
                dtMs = dtMs,
            )
        sendControl(output.command)
        val speed = horizontalSpeed(telemetry)
        val reached =
            if (isFlyThrough()) {
                output.horizontalErrorM <= config.flyThroughRadiusM &&
                    speed <= config.flyThroughMaxSpeedMs
            } else {
                output.horizontalErrorM <= config.hoverArrivalRadiusM &&
                    speed <= config.hoverArrivalSpeedMs
            }
        if (reached) {
            captureAttempt = 0
            captureStableSinceMs = null
            transitionTo(ExecutorState.CAPTURE, nowMs)
            saveSnapshot(nowMs)
        }
    }

    private suspend fun handleCapture(
        nowMs: Long,
        dtMs: Long,
    ) {
        val point = pointByIndex[nextPointIndex]
        if (point == null) {
            enterRth(RthReason.MISSION_COMPLETE, nowMs)
            return
        }
        if (batteryBelowThreshold()) {
            triggerBatterySwapRth(nowMs)
            return
        }
        if (!ensurePositionController() || !ensureVirtualStickEnabled(nowMs)) {
            return
        }
        val controllerState = positionController ?: return
        val telemetry = controller.telemetry.value
        val output =
            controllerState.update(
                telemetry = telemetry,
                targetLatitude = point.lat,
                targetLongitude = point.lon,
                targetAltitudeM = effectiveAltitudeM,
                maxHorizontalSpeedMs = maxHorizontalSpeedMs(),
                desiredHeadingDeg = desiredHeadingForPoint(point),
                dtMs = dtMs,
            )
        sendControl(output.command)

        val speed = horizontalSpeed(telemetry)
        val inCaptureWindow =
            if (isFlyThrough()) {
                output.horizontalErrorM <= config.flyThroughRadiusM &&
                    speed <= config.flyThroughMaxSpeedMs
            } else {
                output.horizontalErrorM <= config.hoverArrivalRadiusM &&
                    speed <= config.hoverArrivalSpeedMs
            }
        val ready =
            if (isFlyThrough()) {
                inCaptureWindow
            } else if (inCaptureWindow) {
                val stableSince = captureStableSinceMs ?: nowMs.also { captureStableSinceMs = it }
                nowMs - stableSince >= config.stabilizationMs
            } else {
                captureStableSinceMs = null
                false
            }
        if (!ready) {
            return
        }

        val result = controller.shootPhoto()
        val afterPhotoNowMs = currentTime(nowMs)
        if (result.isSuccess) {
            val photo = result.getOrThrow()
            journal.record(
                JournalEvent(
                    type = RunEventType.PHOTO_TAKEN,
                    timestampMs = photo.timestampMs,
                    pointIndex = point.index,
                    filename = photo.fileName,
                    details =
                        mapOf(
                            "latitude" to photo.latitude.toString(),
                            "longitude" to photo.longitude.toString(),
                            "altitude_m" to photo.altitudeRelativeM.toString(),
                            "sequence" to photo.sequenceNumber.toString(),
                        ),
                ),
            )
            lastConfirmedPointIndex = point.index
            advanceAfterPoint(point, afterPhotoNowMs)
        } else {
            captureAttempt += 1
            journal.record(
                JournalEvent(
                    type = RunEventType.ERROR,
                    timestampMs = afterPhotoNowMs,
                    pointIndex = point.index,
                    details =
                        mapOf(
                            "code" to "photo_failed",
                            "attempt" to captureAttempt.toString(),
                            "message" to (result.exceptionOrNull()?.message ?: "unknown"),
                        ),
                ),
            )
            if (captureAttempt > config.maxPhotoRetries) {
                missedPointIndices += point.index
                journal.record(
                    JournalEvent(
                        type = RunEventType.ERROR,
                        timestampMs = afterPhotoNowMs,
                        pointIndex = point.index,
                        details =
                            mapOf(
                                "code" to "photo_missed",
                                "attempts" to captureAttempt.toString(),
                            ),
                    ),
                )
                advanceAfterPoint(point, afterPhotoNowMs)
            } else {
                captureStableSinceMs = null
                saveSnapshot(afterPhotoNowMs)
            }
        }
    }

    private suspend fun advanceAfterPoint(
        point: PhotoPoint,
        nowMs: Long,
    ) {
        captureAttempt = 0
        captureStableSinceMs = null
        climbStableSinceMs = null
        val nextPoint = nextPointAfter(point.index)
        if (nextPoint == null) {
            nextPointIndex = point.index + 1
            enterRth(RthReason.MISSION_COMPLETE, nowMs)
            return
        }
        nextPointIndex = nextPoint.index
        val splitBoundary = isEndOfBatterySplit(point.index)
        if (splitBoundary || batteryBelowThreshold()) {
            resumePointIndex = nextPoint.index
            enterRth(RthReason.BATTERY_SWAP, nowMs)
            return
        }
        // Punctul ratat (dacă există) este deja în missedPointIndices; continuăm cu următorul.
        startGotoPoint(nextPoint, nowMs)
    }

    private suspend fun startGotoPoint(
        point: PhotoPoint,
        nowMs: Long,
    ) {
        captureAttempt = 0
        captureStableSinceMs = null
        climbStableSinceMs = null
        transitionTo(ExecutorState.GOTO_POINT, nowMs)
        if (lastStartedLeg != point.leg) {
            lastStartedLeg = point.leg
            journal.record(
                JournalEvent(
                    type = RunEventType.LEG_STARTED,
                    timestampMs = nowMs,
                    pointIndex = point.index,
                    details = mapOf("leg" to point.leg.toString()),
                ),
            )
        }
        saveSnapshot(nowMs)
    }

    private suspend fun triggerBatterySwapRth(nowMs: Long) {
        if (state == ExecutorState.RTH || state == ExecutorState.BATTERY_SWAP) {
            return
        }
        resumePointIndex = nextPointIndex
        enterRth(RthReason.BATTERY_SWAP, nowMs)
    }

    private suspend fun enterRth(
        reason: RthReason,
        nowMs: Long,
        emitBatterySwapEvent: Boolean = true,
    ) {
        rthReason = reason
        if (reason == RthReason.BATTERY_SWAP && emitBatterySwapEvent) {
            journal.record(
                JournalEvent(
                    type = RunEventType.BATTERY_SWAP_REQUIRED,
                    timestampMs = nowMs,
                    pointIndex = resumePointIndex,
                    details =
                        mapOf(
                            "resume_point" to resumePointIndex.toString(),
                            "last_confirmed_point" to (lastConfirmedPointIndex?.toString() ?: ""),
                        ),
                ),
            )
        }
        controller.disableVirtualStick()
        transitionTo(ExecutorState.RTH, nowMs)
        journal.record(
            JournalEvent(
                type = RunEventType.RTH_STARTED,
                timestampMs = nowMs,
                pointIndex = resumePointIndex,
                details = mapOf("reason" to reason.name.lowercase(Locale.US)),
            ),
        )
        if (controller.telemetry.value.isFlying) {
            val result = controller.returnToHome()
            if (result.isFailure) {
                journal.record(
                    JournalEvent(
                        type = RunEventType.ERROR,
                        timestampMs = nowMs,
                        details =
                            mapOf(
                                "code" to "rth_failed",
                                "message" to (result.exceptionOrNull()?.message ?: "unknown"),
                            ),
                    ),
                )
            }
        }
        saveSnapshot(nowMs)
    }

    private suspend fun handleRth(nowMs: Long) {
        val telemetry = controller.telemetry.value
        val lowAndNotReturning =
            !telemetry.isReturningHome &&
                telemetry.altitudeRelativeM <= RTH_GROUND_TOLERANCE_M
        if (!telemetry.isFlying || lowAndNotReturning) {
            transitionTo(ExecutorState.LANDING, nowMs)
            saveSnapshot(nowMs)
        }
    }

    private suspend fun handleLanding(nowMs: Long) {
        val telemetry = controller.telemetry.value
        if (telemetry.isFlying) {
            val result = controller.land()
            if (result.isSuccess) {
                return
            }
            journal.record(
                JournalEvent(
                    type = RunEventType.ERROR,
                    timestampMs = nowMs,
                    details =
                        mapOf(
                            "code" to "land_failed",
                            "message" to (result.exceptionOrNull()?.message ?: "unknown"),
                        ),
                ),
            )
            return
        }
        journal.record(JournalEvent(RunEventType.LANDED, nowMs))
        when (rthReason) {
            RthReason.BATTERY_SWAP -> {
                nextPointIndex = resumePointIndex
                transitionTo(ExecutorState.BATTERY_SWAP, nowMs)
                saveSnapshot(nowMs)
            }
            RthReason.MISSION_COMPLETE -> {
                val outcome = if (missedPointIndices.isEmpty()) RunOutcome.COMPLETED else RunOutcome.PARTIAL
                finishTerminal(ExecutorState.DONE, outcome, nowMs)
            }
            RthReason.PILOT_RTH -> {
                val outcome = if (lastConfirmedPointIndex != null) RunOutcome.PARTIAL else RunOutcome.ABORTED
                finishTerminal(ExecutorState.ABORTED, outcome, nowMs)
            }
            RthReason.ABORT -> finishTerminal(ExecutorState.ABORTED, RunOutcome.ABORTED, nowMs)
            RthReason.SAFETY -> finishTerminal(ExecutorState.ABORTED, RunOutcome.ABORTED, nowMs)
            null -> finishTerminal(ExecutorState.ABORTED, RunOutcome.ABORTED, nowMs)
        }
    }

    private suspend fun finishTerminal(
        terminalState: ExecutorState,
        outcome: RunOutcome,
        nowMs: Long,
    ) {
        if (ExecutorStateMachine.isTerminal(state)) {
            return
        }
        transitionTo(terminalState, nowMs)
        if (runStarted && !finishedRun) {
            finishedRun = true
            journal.record(
                JournalEvent(
                    type = RunEventType.RUN_FINISHED,
                    timestampMs = nowMs,
                    pointIndex = lastConfirmedPointIndex,
                    details =
                        mapOf(
                            "status" to outcome.name.lowercase(Locale.US),
                            "missed_points" to missedPointIndices.sorted().joinToString(","),
                            "last_confirmed_point" to (lastConfirmedPointIndex?.toString() ?: ""),
                        ),
                ),
            )
        }
        saveSnapshot(nowMs)
    }

    private suspend fun handlePause(
        reason: PauseReason,
        nowMs: Long,
    ) {
        if (state !in PAUSABLE_STATES) {
            return
        }
        val from = state
        pausedFromState = from
        pauseReason = reason
        captureStableSinceMs = null
        climbStableSinceMs = null
        controller.disableVirtualStick()
        transitionTo(ExecutorState.PAUSED, nowMs)
        if (reason == PauseReason.PILOT) {
            journal.record(
                JournalEvent(
                    type = RunEventType.PILOT_OVERRIDE,
                    timestampMs = nowMs,
                    pointIndex = nextPointIndex,
                    details = mapOf("reason" to "pause"),
                ),
            )
        }
        journal.record(
            JournalEvent(
                type = RunEventType.PAUSED,
                timestampMs = nowMs,
                pointIndex = nextPointIndex,
                details = mapOf("reason" to reason.name.lowercase(Locale.US)),
            ),
        )
        saveSnapshot(nowMs)
    }

    private suspend fun handleResume(nowMs: Long) {
        if (state != ExecutorState.PAUSED) {
            return
        }
        val targetState = pausedFromState ?: ExecutorState.GOTO_POINT
        pausedFromState = null
        pauseReason = null
        if (targetState == ExecutorState.CAPTURE) {
            captureStableSinceMs = null
        }
        if (targetState == ExecutorState.CLIMB) {
            climbStableSinceMs = null
        }
        transitionTo(targetState, nowMs)
        journal.record(
            JournalEvent(
                type = RunEventType.RESUMED,
                timestampMs = nowMs,
                pointIndex = nextPointIndex,
                details = mapOf("state" to targetState.name.lowercase(Locale.US)),
            ),
        )
        saveSnapshot(nowMs)
    }

    private suspend fun handlePilotRth(nowMs: Long) {
        when (state) {
            ExecutorState.TAKEOFF,
            ExecutorState.CLIMB,
            ExecutorState.GOTO_POINT,
            ExecutorState.CAPTURE,
            ExecutorState.PAUSED,
            -> {
                journal.record(
                    JournalEvent(
                        type = RunEventType.PILOT_OVERRIDE,
                        timestampMs = nowMs,
                        pointIndex = nextPointIndex,
                        details = mapOf("reason" to "rth"),
                    ),
                )
                enterRth(RthReason.PILOT_RTH, nowMs)
            }
            ExecutorState.READY,
            ExecutorState.PREFLIGHT,
            ExecutorState.BATTERY_SWAP,
            -> finishTerminal(ExecutorState.ABORTED, RunOutcome.ABORTED, nowMs)
            ExecutorState.RTH -> rthReason = RthReason.PILOT_RTH
            else -> Unit
        }
    }

    private suspend fun handleAbort(nowMs: Long) {
        when (state) {
            ExecutorState.TAKEOFF,
            ExecutorState.CLIMB,
            ExecutorState.GOTO_POINT,
            ExecutorState.CAPTURE,
            ExecutorState.PAUSED,
            -> {
                journal.record(
                    JournalEvent(
                        type = RunEventType.PILOT_OVERRIDE,
                        timestampMs = nowMs,
                        pointIndex = nextPointIndex,
                        details = mapOf("reason" to "abort"),
                    ),
                )
                enterRth(RthReason.ABORT, nowMs)
            }
            ExecutorState.RTH -> {
                rthReason = RthReason.ABORT
                journal.record(
                    JournalEvent(
                        type = RunEventType.PILOT_OVERRIDE,
                        timestampMs = nowMs,
                        pointIndex = nextPointIndex,
                        details = mapOf("reason" to "abort"),
                    ),
                )
            }
            ExecutorState.LANDING -> rthReason = RthReason.ABORT
            ExecutorState.IDLE -> transitionTo(ExecutorState.ABORTED, nowMs)
            ExecutorState.PREFLIGHT,
            ExecutorState.READY,
            ExecutorState.BATTERY_SWAP,
            -> finishTerminal(ExecutorState.ABORTED, RunOutcome.ABORTED, nowMs)
            else -> Unit
        }
    }

    private suspend fun handleBatterySwapConfirmed(nowMs: Long) {
        if (state != ExecutorState.BATTERY_SWAP) {
            return
        }
        nextPointIndex = resumePointIndex
        transitionTo(ExecutorState.PREFLIGHT, nowMs)
        saveSnapshot(nowMs)
    }

    private suspend fun handleSafetyBatterySwap(nowMs: Long) {
        val requestedResume = requestedResumePointIndex
        requestedResumePointIndex = null
        val resume = requestedResume ?: nextPointIndex
        when (state) {
            ExecutorState.TAKEOFF,
            ExecutorState.CLIMB,
            ExecutorState.GOTO_POINT,
            ExecutorState.CAPTURE,
            ExecutorState.PAUSED,
            -> {
                resumePointIndex = resume
                nextPointIndex = resume
                enterRth(
                    reason = RthReason.BATTERY_SWAP,
                    nowMs = nowMs,
                    emitBatterySwapEvent = false,
                )
            }
            ExecutorState.RTH -> {
                resumePointIndex = resume
                rthReason = RthReason.BATTERY_SWAP
                saveSnapshot(nowMs)
            }
            else -> Unit
        }
    }

    private suspend fun handleSafetyRth(nowMs: Long) {
        when (state) {
            ExecutorState.TAKEOFF,
            ExecutorState.CLIMB,
            ExecutorState.GOTO_POINT,
            ExecutorState.CAPTURE,
            ExecutorState.PAUSED,
            -> enterRth(RthReason.SAFETY, nowMs)
            ExecutorState.IDLE,
            ExecutorState.PREFLIGHT,
            ExecutorState.READY,
            ExecutorState.BATTERY_SWAP,
            -> finishTerminal(ExecutorState.ABORTED, RunOutcome.ABORTED, nowMs)
            else -> Unit
        }
    }

    private suspend fun ensurePositionController(): Boolean {
        val telemetry = controller.telemetry.value
        if (positionController != null) {
            return true
        }
        val home =
            if (telemetry.homeRecorded) {
                telemetry.homeLatitude to telemetry.homeLongitude
            } else if (telemetry.latitude != 0.0 || telemetry.longitude != 0.0) {
                telemetry.latitude to telemetry.longitude
            } else {
                return false
            }
        homeLatitude = home.first
        homeLongitude = home.second
        positionController = PositionController(config, homeLatitude, homeLongitude)
        return true
    }

    private suspend fun ensureVirtualStickEnabled(nowMs: Long): Boolean {
        if (controller.telemetry.value.isVirtualStickEnabled) {
            return true
        }
        val result = controller.enableVirtualStick()
        if (result.isSuccess) {
            return true
        }
        journal.record(
            JournalEvent(
                type = RunEventType.ERROR,
                timestampMs = nowMs,
                details =
                    mapOf(
                        "code" to "virtual_stick_failed",
                        "message" to (result.exceptionOrNull()?.message ?: "unknown"),
                    ),
            ),
        )
        if (controller.telemetry.value.isFlying) {
            enterRth(RthReason.SAFETY, nowMs)
        } else {
            finishTerminal(ExecutorState.ABORTED, RunOutcome.ABORTED, nowMs)
        }
        return false
    }

    private fun sendControl(command: VelocityCommand) {
        lastSentCommand = command
        controller.sendVelocity(command)
    }

    private fun maxHorizontalSpeedMs(): Double {
        return min(mission.speedMs.coerceAtLeast(MIN_MISSION_SPEED_MS), config.maxHorizontalSpeedMs)
    }

    private fun horizontalSpeed(telemetry: Telemetry): Double {
        return hypot(telemetry.velocityNorthMs, telemetry.velocityEastMs)
    }

    private fun isFlyThrough(): Boolean = mission.captureMode == CAPTURE_MODE_FLY_THROUGH

    private fun batteryBelowThreshold(): Boolean {
        return controller.telemetry.value.batteryPct <= mission.limits.minBatteryPctToContinue
    }

    private fun nextPointAfter(index: Int): PhotoPoint? = points.firstOrNull { it.index > index }

    private fun isEndOfBatterySplit(pointIndex: Int): Boolean {
        val split = mission.batterySplits.firstOrNull { pointIndex in it.firstPoint..it.lastPoint } ?: return false
        return split.lastPoint == pointIndex && nextPointAfter(pointIndex) != null
    }

    private fun desiredHeadingForPoint(point: PhotoPoint): Double? {
        val leg =
            mission.legs.firstOrNull { it.index == point.leg || point.index in it.startPoint..it.endPoint }
                ?: return null
        return bearingForLeg(leg)
    }

    private fun bearingForLeg(leg: MissionLeg): Double? {
        val start = pointByIndex[leg.startPoint]
        val end = pointByIndex[leg.endPoint]
        if (start != null && end != null && (start.lat != end.lat || start.lon != end.lon)) {
            return bearingDegrees(start.lon, start.lat, end.lon, end.lat)
        }
        val allPoints = points
        val position = allPoints.indexOfFirst { it.index == leg.startPoint }
        if (position >= 0 && position + 1 < allPoints.size) {
            val from = allPoints[position]
            val to = allPoints[position + 1]
            return bearingDegrees(from.lon, from.lat, to.lon, to.lat)
        }
        return null
    }

    private fun bearingDegrees(
        fromLon: Double,
        fromLat: Double,
        toLon: Double,
        toLat: Double,
    ): Double? {
        val latScale = cosDegrees((fromLat + toLat) / 2.0)
        val east = (toLon - fromLon) * latScale
        val north = toLat - fromLat
        if (abs(east) < MIN_BEARING_DELTA_DEG && abs(north) < MIN_BEARING_DELTA_DEG) {
            return null
        }
        return normalizeDegrees(Math.toDegrees(atan2(east, north)))
    }

    private fun cosDegrees(value: Double): Double = kotlin.math.cos(Math.toRadians(value))

    private fun normalizeDegrees(value: Double): Double {
        val wrapped = value % FULL_CIRCLE_DEG
        return if (wrapped < 0.0) wrapped + FULL_CIRCLE_DEG else wrapped
    }

    private suspend fun saveSnapshot(nowMs: Long) {
        val store = snapshotStore ?: return
        store.save(buildSnapshot(nowMs))
    }

    private fun buildSnapshot(nowMs: Long): ExecutorSnapshot =
        ExecutorSnapshot(
            missionId = mission.missionId,
            localRunId = localRunId,
            state = state,
            nextPointIndex = nextPointIndex,
            lastConfirmedPointIndex = lastConfirmedPointIndex,
            missedPointIndices = missedPointIndices.sorted(),
            resumePointIndex = resumePointIndex,
            rthReason = rthReason,
            pausedFromState = pausedFromState,
            pauseReason = pauseReason,
            captureAttempt = captureAttempt,
            lastStartedLeg = lastStartedLeg,
            updatedAtMs = nowMs,
        )

    private fun transitionTo(
        newState: ExecutorState,
        nowMs: Long,
    ) {
        if (state == newState && (state == ExecutorState.CAPTURE || state == ExecutorState.PAUSED)) {
            return
        }
        check(ExecutorStateMachine.canTransition(state, newState)) {
            "Tranziție invalidă: $state -> $newState"
        }
        transitions += StateTransition(state, newState, nowMs)
        state = newState
        _state.value = newState
    }

    private fun defaultNowMs(): Long {
        val telemetryNow = controller.telemetry.value.timestampMs
        return if (telemetryNow > 0L) telemetryNow else System.currentTimeMillis()
    }

    private fun currentTime(fallbackMs: Long): Long = max(fallbackMs, controller.telemetry.value.timestampMs)

    private enum class ExecutorInput {
        START,
        CONFIRM_TAKEOFF,
        PAUSE_PILOT,
        RESUME,
        PILOT_RTH,
        ABORT,
        CONFIRM_BATTERY_SWAP,
        SAFETY_PAUSE,
        SAFETY_RTH,
        SAFETY_BATTERY_SWAP,
    }

    companion object {
        fun restore(
            mission: MissionPlan,
            controller: DroneController,
            snapshot: ExecutorSnapshot,
            journal: MissionRunJournal,
            snapshotStore: ExecutorSnapshotStore? = null,
            config: ExecutorConfig = ExecutorConfig(),
            preflightGate: (() -> PreflightReport)? = null,
        ): MissionExecutor =
            MissionExecutor(
                mission = mission,
                controller = controller,
                localRunId = snapshot.localRunId,
                journal = journal,
                snapshotStore = snapshotStore,
                config = config,
                restoredSnapshot = snapshot,
                preflightGate = preflightGate,
            )

        private const val CAPTURE_MODE_FLY_THROUGH = "fly_through"
        private const val MAX_TICK_GAP_MS = 250L
        private const val MIN_MISSION_SPEED_MS = 0.1
        private const val RTH_GROUND_TOLERANCE_M = 0.2
        private const val MIN_BEARING_DELTA_DEG = 1e-9
        private const val FULL_CIRCLE_DEG = 360.0
        private val PAUSABLE_STATES =
            setOf(
                ExecutorState.TAKEOFF,
                ExecutorState.CLIMB,
                ExecutorState.GOTO_POINT,
                ExecutorState.CAPTURE,
            )
        private val CONTROL_STATES =
            setOf(
                ExecutorState.CLIMB,
                ExecutorState.GOTO_POINT,
                ExecutorState.CAPTURE,
            )
    }
}
