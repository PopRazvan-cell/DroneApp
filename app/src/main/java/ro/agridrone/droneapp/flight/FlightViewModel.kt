@file:Suppress(
    "CyclomaticComplexMethod",
    "LargeClass",
    "LongMethod",
    "MagicNumber",
    "NestedBlockDepth",
    "ReturnCount",
    "TooGenericExceptionCaught",
    "TooManyFunctions",
)

package ro.agridrone.droneapp.flight

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ro.agridrone.core.data.db.DroneDatabase
import ro.agridrone.core.data.executor.RoomExecutorSnapshotStore
import ro.agridrone.core.data.executor.RunRepositoryMissionJournal
import ro.agridrone.core.data.repository.RunRepository
import ro.agridrone.core.data.sync.SyncScheduler
import ro.agridrone.core.mission.MissionPlan
import ro.agridrone.core.mission.MissionValidationResult
import ro.agridrone.core.mission.MissionValidator
import ro.agridrone.core.mission.executor.ExecutorState
import ro.agridrone.core.mission.executor.JournalEvent
import ro.agridrone.core.mission.executor.MissionExecutor
import ro.agridrone.core.mission.executor.MissionExecutorRunner
import ro.agridrone.core.mission.safety.GeofenceMath
import ro.agridrone.core.mission.safety.PilotConfirmations
import ro.agridrone.core.mission.safety.PreflightChecker
import ro.agridrone.core.mission.safety.SafetyDirective
import ro.agridrone.core.mission.safety.SafetyMonitor
import ro.agridrone.core.mission.safety.SafetyRule
import ro.agridrone.core.model.MissionRunStatus
import ro.agridrone.core.model.RunEventType
import ro.agridrone.drone.api.DroneController
import ro.agridrone.drone.api.DroneEvent
import ro.agridrone.drone.api.VelocityCommand
import ro.agridrone.droneapp.di.DroneControllerProvider
import ro.agridrone.droneapp.di.DroneControllerSession
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject

@HiltViewModel
class FlightViewModel
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        savedStateHandle: SavedStateHandle,
        private val runRepository: RunRepository,
        private val database: DroneDatabase,
        private val controllerProvider: DroneControllerProvider,
    ) : ViewModel() {
        private val missionId: String = checkNotNull(savedStateHandle["missionId"])

        private val _state = MutableStateFlow(FlightUiState())
        val state: StateFlow<FlightUiState> = _state.asStateFlow()

        private val controlExecutor =
            Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "flight-control-10hz").apply { isDaemon = true }
            }
        private val controlDispatcher: ExecutorCoroutineDispatcher = controlExecutor.asCoroutineDispatcher()
        private val controlScope = CoroutineScope(SupervisorJob() + controlDispatcher)

        private var mission: MissionPlan? = null
        private var session: DroneControllerSession? = null
        private var controller: DroneController? = null
        private var eventsJob: Job? = null
        private var connectJob: Job? = null
        private var stateJob: Job? = null
        private var runnerJob: Job? = null
        private var safetyJob: Job? = null
        private var tickerJob: Job? = null
        private var executor: MissionExecutor? = null
        private var safetyMonitor: SafetyMonitor? = null
        private var localRunId: String? = null

        private val startingMission = AtomicBoolean(false)
        private val pendingTakeoffConfirmation = AtomicBoolean(false)
        private val resumeMode = AtomicBoolean(false)
        private val summaryFinalized = AtomicBoolean(false)
        private val descendActive = AtomicBoolean(false)
        private val batterySwaps = AtomicInteger(0)
        private val alertSequence = AtomicLong(0)
        private val terminalSinceMs = AtomicLong(0)
        private val flightStartedAtMs = AtomicLong(0)
        private val terminalFinishedAtMs = AtomicLong(0)

        @Volatile
        private var finalOutcome: FlightOutcome? = null

        init {
            tickerJob =
                viewModelScope.launch {
                    while (isActive) {
                        delay(UI_REFRESH_PERIOD_MS)
                        refreshUiState()
                    }
                }
            loadMission()
        }

        fun onAreaClearChange(enabled: Boolean) {
            updateConfirmations { it.copy(areaClear = enabled) }
        }

        fun onVlosChange(enabled: Boolean) {
            updateConfirmations { it.copy(vlos = enabled) }
        }

        fun onWindChange(enabled: Boolean) {
            updateConfirmations { it.copy(windAcceptable = enabled) }
        }

        fun retryConnect() {
            connectController()
        }

        fun startMission() {
            val current = _state.value
            val plan = mission ?: return
            val activeController = controller ?: return
            if (current.stage != FlightStage.PREFLIGHT || !current.canStartMission) {
                return
            }
            if (!startingMission.compareAndSet(false, true)) {
                return
            }
            _state.update { it.copy(canStartMission = false, error = null) }
            viewModelScope.launch {
                try {
                    val runId = runRepository.createRun(plan.missionId)
                    localRunId = runId
                    resetRuntimeFlags()
                    pendingTakeoffConfirmation.set(true)
                    flightStartedAtMs.set(System.currentTimeMillis())
                    val journal =
                        CallbackMissionJournal(
                            delegate = RunRepositoryMissionJournal(runRepository, runId),
                            onEvent = ::onJournalEvent,
                        )
                    val snapshotStore = RoomExecutorSnapshotStore(database)
                    val newExecutor =
                        MissionExecutor(
                            mission = plan,
                            controller = activeController,
                            localRunId = runId,
                            journal = journal,
                            snapshotStore = snapshotStore,
                            preflightGate = {
                                PreflightChecker.evaluate(
                                    mission = plan,
                                    telemetry = activeController.telemetry.value,
                                    confirmations = _state.value.pilotConfirmations,
                                    isResume = resumeMode.get(),
                                    missionValid = true,
                                )
                            },
                        )
                    val newMonitor =
                        SafetyMonitor(
                            mission = plan,
                            controller = activeController,
                            journal = journal,
                            progressProvider = { newExecutor.currentSnapshot().nextPointIndex },
                            directiveHandler = { directive -> onSafetyDirective(directive, newExecutor) },
                        )
                    executor = newExecutor
                    safetyMonitor = newMonitor
                    stateJob =
                        viewModelScope.launch {
                            newExecutor.stateFlow.collect { executorState -> onExecutorStateChanged(executorState) }
                        }
                    _state.update {
                        it.copy(
                            stage = FlightStage.FLIGHT,
                            executorState = ExecutorState.IDLE,
                            completedPointIndices = emptySet(),
                            missedPointIndices = emptySet(),
                            currentPointOrdinal = 1,
                            elapsedMs = 0L,
                            alerts = emptyList(),
                            lastPhotoName = null,
                            summary = null,
                            syncRequested = false,
                            canStartMission = false,
                        )
                    }
                    withContext(controlDispatcher) {
                        newExecutor.start()
                        runnerJob =
                            MissionExecutorRunner(
                                executor = newExecutor,
                                dispatcher = controlDispatcher,
                            ).start(controlScope)
                    }
                    safetyJob =
                        viewModelScope.launch(controlDispatcher) {
                            while (isActive && !newExecutor.isTerminal()) {
                                runCatching { newMonitor.tick(System.currentTimeMillis()) }
                                delay(CONTROL_PERIOD_MS)
                            }
                        }
                } catch (error: Exception) {
                    _state.update {
                        it.copy(
                            stage = FlightStage.PREFLIGHT,
                            error = "Nu am putut porni misiunea: ${error.message ?: error.javaClass.simpleName}",
                            canStartMission = false,
                        )
                    }
                    addAlert(
                        FlightAlertLevel.CRITICAL,
                        "START EȘUAT",
                        error.message ?: "Misiunea nu a putut fi pornită.",
                    )
                    localRunId?.let { runId ->
                        runCatching {
                            runRepository.finishRun(
                                runId,
                                MissionRunStatus.ABORTED,
                                finishedAt = System.currentTimeMillis(),
                            )
                        }
                    }
                    localRunId = null
                } finally {
                    startingMission.set(false)
                }
            }
        }

        fun togglePause() {
            val activeExecutor = executor ?: return
            val state = _state.value.executorState
            if (state == ExecutorState.PAUSED) {
                runOnControl {
                    safetyMonitor?.notifyPilotResume()
                    activeExecutor.resume()
                }
                return
            }
            if (state !in PAUSABLE_STATES) {
                return
            }
            _state.update { it.copy(executorState = ExecutorState.PAUSED) }
            requestVirtualStickDisableAsync()
            runOnControl {
                safetyMonitor?.notifyPilotIntervention()
                activeExecutor.pause()
            }
        }

        fun requestRth() {
            val activeExecutor = executor ?: return
            val state = _state.value.executorState
            if (state !in RTH_ALLOWED_STATES) {
                return
            }
            _state.update { it.copy(executorState = ExecutorState.RTH) }
            requestVirtualStickDisableAsync()
            runOnControl {
                safetyMonitor?.notifyPilotIntervention()
                activeExecutor.returnToHome()
            }
        }

        fun requestAbort() {
            val activeExecutor = executor ?: return
            if (activeExecutor.isTerminal()) {
                return
            }
            _state.update { it.copy(executorState = ExecutorState.RTH) }
            requestVirtualStickDisableAsync()
            runOnControl {
                safetyMonitor?.notifyPilotIntervention()
                activeExecutor.abort()
            }
        }

        fun confirmBatterySwap() {
            val activeExecutor = executor ?: return
            if (_state.value.executorState != ExecutorState.BATTERY_SWAP) {
                return
            }
            resumeMode.set(true)
            pendingTakeoffConfirmation.set(true)
            runOnControl { activeExecutor.confirmBatterySwap() }
        }

        fun confirmTakeoff() {
            pendingTakeoffConfirmation.set(false)
            runOnControl { executor?.confirmTakeoff() }
        }

        fun onBackBlocked() {
            addAlert(
                FlightAlertLevel.WARNING,
                "ZBOR ACTIV",
                "Folosește butonul Abort pentru a opri zborul în siguranță.",
            )
        }

        fun syncNow() {
            SyncScheduler.enqueue(context)
            _state.update { it.copy(syncRequested = true) }
        }

        fun resumeMission() {
            val plan = mission ?: return
            stopFlightJobs()
            resetRuntimeFlags()
            releaseSession()
            _state.update {
                FlightUiState(
                    loading = false,
                    mission = plan,
                    stage = FlightStage.PREFLIGHT,
                    simulated = it.simulated,
                    totalPoints = plan.photoPoints.size,
                    totalBatteries = totalBatteriesFor(plan),
                )
            }
            refreshPreflight()
            prepareController(plan)
        }

        override fun onCleared() {
            val wasActive = executor?.isTerminal() == false
            stopFlightJobs()
            tickerJob?.cancel()
            if (wasActive) {
                controller?.sendVelocity(VelocityCommand.ZERO)
            }
            releaseSession()
            controlScope.cancel()
            controlDispatcher.close()
            super.onCleared()
        }

        private fun loadMission() {
            viewModelScope.launch {
                val missions = runCatching { runRepository.observeMissions().first() }.getOrDefault(emptyList())
                val entity = missions.firstOrNull { it.id == missionId }
                if (entity == null) {
                    _state.update {
                        it.copy(loading = false, error = "Misiunea nu este descărcată local.")
                    }
                    return@launch
                }
                when (val validation = MissionValidator.validate(entity.json)) {
                    is MissionValidationResult.Invalid -> {
                        _state.update { it.copy(loading = false, error = validation.message) }
                    }
                    is MissionValidationResult.Valid -> {
                        val plan = validation.mission
                        mission = plan
                        _state.update {
                            FlightUiState(
                                loading = false,
                                mission = plan,
                                totalPoints = plan.photoPoints.size,
                                totalBatteries = totalBatteriesFor(plan),
                            )
                        }
                        prepareController(plan)
                    }
                }
            }
        }

        private fun prepareController(plan: MissionPlan) {
            releaseSession()
            val newSession = controllerProvider.create(plan)
            session = newSession
            controller = newSession.controller
            _state.update {
                it.copy(
                    simulated = newSession.simulated,
                    controllerConnected = false,
                    controllerMessage =
                        if (newSession.simulated) {
                            "Se pornește simulatorul..."
                        } else {
                            "Se conectează drona DJI..."
                        },
                )
            }
            eventsJob =
                viewModelScope.launch {
                    newSession.controller.events.collect { event -> handleControllerEvent(event) }
                }
            connectController()
        }

        private fun connectController() {
            val activeController = controller ?: return
            val simulated = session?.simulated == true
            connectJob?.cancel()
            connectJob =
                viewModelScope.launch {
                    val message =
                        if (simulated) {
                            "Se pornește simulatorul..."
                        } else {
                            "Se caută drona DJI..."
                        }
                    _state.update {
                        it.copy(controllerConnected = false, controllerMessage = message)
                    }
                    val result =
                        try {
                            activeController.connect()
                        } catch (error: Exception) {
                            Result.failure(error)
                        }
                    result.fold(
                        onSuccess = { info ->
                            _state.update {
                                it.copy(
                                    controllerConnected = true,
                                    controllerMessage = "Conectat: ${info.model} (${info.firmwareVersion})",
                                )
                            }
                            refreshPreflight()
                        },
                        onFailure = { error ->
                            _state.update {
                                it.copy(
                                    controllerConnected = false,
                                    controllerMessage =
                                        "Eroare conectare: ${error.message ?: error.javaClass.simpleName}",
                                )
                            }
                            refreshPreflight()
                        },
                    )
                }
        }

        private fun releaseSession() {
            eventsJob?.cancel()
            eventsJob = null
            val oldSession = session
            session = null
            controller = null
            if (oldSession?.closeOnRelease == true) {
                runCatching { (oldSession.controller as? AutoCloseable)?.close() }
            }
        }

        private fun updateConfirmations(transform: (PilotConfirmations) -> PilotConfirmations) {
            _state.update { it.copy(pilotConfirmations = transform(it.pilotConfirmations)) }
            refreshPreflight()
        }

        private fun refreshUiState() {
            val current = _state.value
            val plan = mission ?: return
            when (current.stage) {
                FlightStage.PREFLIGHT -> refreshPreflight()
                FlightStage.FLIGHT -> refreshFlightState(plan)
                FlightStage.SUMMARY -> {
                    val now = System.currentTimeMillis()
                    _state.update { state ->
                        state.copy(alerts = state.alerts.filter { it.expiresAtMs > now })
                    }
                }
            }
        }

        private fun refreshPreflight() {
            val plan = mission ?: return
            val current = _state.value
            if (current.stage != FlightStage.PREFLIGHT) {
                return
            }
            val activeController = controller
            val telemetry = activeController?.telemetry?.value ?: current.telemetry
            val connected = activeController?.telemetry?.value?.isConnected == true
            val report =
                PreflightChecker.evaluate(
                    mission = plan,
                    telemetry = telemetry,
                    confirmations = current.pilotConfirmations,
                    isResume = false,
                    missionValid = true,
                )
            val canStart =
                connected &&
                    report.passed &&
                    current.stage == FlightStage.PREFLIGHT &&
                    !startingMission.get()
            val now = System.currentTimeMillis()
            _state.update {
                it.copy(
                    telemetry = telemetry,
                    controllerConnected = connected,
                    preflightChecks = report.checks,
                    canStartMission = canStart,
                    alerts = it.alerts.filter { alert -> alert.expiresAtMs > now },
                )
            }
        }

        private fun refreshFlightState(plan: MissionPlan) {
            val activeController = controller
            val telemetry = activeController?.telemetry?.value ?: _state.value.telemetry
            val connected = telemetry.isConnected
            val now = System.currentTimeMillis()
            val activeExecutor = executor
            val snapshot = activeExecutor?.currentSnapshot()
            val nextPointIndex = snapshot?.nextPointIndex ?: 0
            val elapsed =
                if (flightStartedAtMs.get() > 0L) {
                    (now - flightStartedAtMs.get()).coerceAtLeast(0L)
                } else {
                    0L
                }
            val distance =
                if (telemetry.homeRecorded) {
                    GeofenceMath.horizontalDistanceMeters(
                        telemetry.latitude,
                        telemetry.longitude,
                        telemetry.homeLatitude,
                        telemetry.homeLongitude,
                    )
                } else {
                    0.0
                }
            val altitudeLimit = safetyMonitor?.maxAltitudeLimitM
            val altitudeRecovered =
                altitudeLimit != null &&
                    telemetry.altitudeRelativeM <= altitudeLimit + ALTITUDE_TOLERANCE_M
            if (descendActive.get() && altitudeRecovered) {
                descendActive.set(false)
                activeController?.sendVelocity(VelocityCommand.ZERO)
                addAlert(
                    FlightAlertLevel.WARNING,
                    "ALTITUDINE",
                    "Altitudinea a revenit în limită. Apasă Reia pentru continuare.",
                )
            }
            _state.update { state ->
                val completed = state.completedPointIndices
                val missed = state.missedPointIndices + snapshot?.missedPointIndices.orEmpty()
                state.copy(
                    telemetry = telemetry,
                    controllerConnected = connected,
                    currentPointOrdinal = ordinalFor(plan, nextPointIndex, completed, missed),
                    currentBattery = batteryFor(plan, nextPointIndex),
                    missedPointIndices = missed,
                    elapsedMs = elapsed,
                    distanceToHomeM = distance,
                    alerts = state.alerts.filter { it.expiresAtMs > now },
                )
            }
            finalizeIfTerminal(now)
        }

        private fun finalizeIfTerminal(now: Long) {
            val activeExecutor = executor ?: return
            if (!activeExecutor.isTerminal() || summaryFinalized.get()) {
                return
            }
            val outcome = finalOutcome
            if (outcome == null) {
                val since = terminalSinceMs.get()
                if (since == 0L || now - since < TERMINAL_FALLBACK_DELAY_MS) {
                    return
                }
            }
            if (!summaryFinalized.compareAndSet(false, true)) {
                return
            }
            val resolvedOutcome = outcome ?: fallbackOutcome(activeExecutor)
            val snapshot = activeExecutor.currentSnapshot()
            val finishedAt = terminalFinishedAtMs.get().takeIf { it > 0L } ?: now
            val current = _state.value
            val duration = (finishedAt - flightStartedAtMs.get()).coerceAtLeast(0L)
            val summary =
                FlightSummary(
                    outcome = resolvedOutcome,
                    photosTaken = current.completedPointIndices.size,
                    missedPoints = maxOf(current.missedPointIndices.size, snapshot.missedPointIndices.size),
                    durationMs = duration,
                    batteriesUsed =
                        (batterySwaps.get() + 1)
                            .coerceAtLeast(1)
                            .coerceAtMost(current.totalBatteries.coerceAtLeast(1)),
                    lastPointIndex = snapshot.lastConfirmedPointIndex,
                    finishedAtMs = finishedAt,
                )
            stopFlightJobs()
            _state.update {
                it.copy(
                    stage = FlightStage.SUMMARY,
                    summary = summary,
                    executorState = activeExecutor.currentState(),
                    alerts = emptyList(),
                    canStartMission = false,
                    elapsedMs = duration,
                )
            }
            val runId = localRunId
            if (runId != null) {
                val status =
                    when (resolvedOutcome) {
                        FlightOutcome.COMPLETED -> MissionRunStatus.COMPLETED
                        FlightOutcome.PARTIAL -> MissionRunStatus.PARTIAL
                        FlightOutcome.ABORTED -> MissionRunStatus.ABORTED
                    }
                viewModelScope.launch {
                    runCatching {
                        runRepository.finishRun(
                            localRunId = runId,
                            status = status,
                            lastPointIndex = snapshot.lastConfirmedPointIndex,
                            finishedAt = finishedAt,
                        )
                    }
                }
            }
            releaseSession()
        }

        private fun stopFlightJobs() {
            runnerJob?.cancel()
            runnerJob = null
            safetyJob?.cancel()
            safetyJob = null
            stateJob?.cancel()
            stateJob = null
            executor = null
            safetyMonitor = null
            pendingTakeoffConfirmation.set(false)
            resumeMode.set(false)
            descendActive.set(false)
        }

        private fun resetRuntimeFlags() {
            startingMission.set(false)
            pendingTakeoffConfirmation.set(false)
            resumeMode.set(false)
            summaryFinalized.set(false)
            descendActive.set(false)
            batterySwaps.set(0)
            terminalSinceMs.set(0L)
            flightStartedAtMs.set(0L)
            terminalFinishedAtMs.set(0L)
            finalOutcome = null
            localRunId = null
        }

        private fun onExecutorStateChanged(state: ExecutorState) {
            _state.update { it.copy(executorState = state) }
            if (state == ExecutorState.READY && pendingTakeoffConfirmation.compareAndSet(true, false)) {
                runOnControl { executor?.confirmTakeoff() }
            }
            if (state == ExecutorState.DONE || state == ExecutorState.ABORTED) {
                terminalSinceMs.compareAndSet(0L, System.currentTimeMillis())
            }
        }

        private fun onJournalEvent(event: JournalEvent) {
            when (event.type) {
                RunEventType.RUN_STARTED -> {
                    if (flightStartedAtMs.get() == 0L) {
                        flightStartedAtMs.set(event.timestampMs)
                    }
                }
                RunEventType.PHOTO_TAKEN -> {
                    val index = event.pointIndex
                    if (index != null) {
                        _state.update { state ->
                            state.copy(
                                completedPointIndices = state.completedPointIndices + index,
                                lastPhotoName = event.filename ?: state.lastPhotoName,
                            )
                        }
                    }
                }
                RunEventType.BATTERY_SWAP_REQUIRED -> {
                    batterySwaps.incrementAndGet()
                    addAlert(
                        FlightAlertLevel.CRITICAL,
                        "SCHIMBĂ BATERIA",
                        "Aterizează și schimbă bateria, apoi confirmă continuarea.",
                    )
                }
                RunEventType.RUN_FINISHED -> {
                    finalOutcome =
                        when (event.details["status"]) {
                            "completed" -> FlightOutcome.COMPLETED
                            "partial" -> FlightOutcome.PARTIAL
                            else -> FlightOutcome.ABORTED
                        }
                    terminalFinishedAtMs.set(event.timestampMs)
                }
                RunEventType.ERROR -> handleJournalError(event)
                RunEventType.RTH_STARTED -> {
                    val reason = event.details["reason"].orEmpty()
                    addAlert(
                        if (reason == "mission_complete") FlightAlertLevel.INFO else FlightAlertLevel.WARNING,
                        "RTH",
                        "RTH pornit (${reason.ifBlank { "necunoscut" }}).",
                    )
                }
                RunEventType.PILOT_OVERRIDE -> {
                    val reason = event.details["reason"].orEmpty()
                    if (reason == "pause") {
                        addAlert(FlightAlertLevel.INFO, "PAUZĂ", "Misiunea a fost pusă în pauză de pilot.")
                    }
                }
                else -> Unit
            }
        }

        private fun handleJournalError(event: JournalEvent) {
            val code = event.details["code"].orEmpty()
            val message = event.details["message"] ?: event.details["messages"] ?: code
            when (code) {
                "photo_missed" -> {
                    val index = event.pointIndex
                    if (index != null) {
                        _state.update { it.copy(missedPointIndices = it.missedPointIndices + index) }
                    }
                    addAlert(
                        FlightAlertLevel.WARNING,
                        "POZĂ RATATĂ",
                        "Punctul ${index ?: "?"} nu a putut fi fotografiat; misiunea continuă.",
                    )
                }
                "photo_failed" -> {
                    val attempt = event.details["attempt"] ?: "?"
                    addAlert(
                        FlightAlertLevel.WARNING,
                        "FOTOGRAFIE EȘUATĂ",
                        "Se reîncearcă la punctul ${event.pointIndex ?: "?"} (încercarea $attempt).",
                    )
                }
                "takeoff_failed", "rth_failed", "virtual_stick_failed" ->
                    addAlert(FlightAlertLevel.CRITICAL, "EROARE ZBOR", message)
                "land_failed", "preflight_blocked" ->
                    addAlert(FlightAlertLevel.WARNING, "EROARE ZBOR", message)
                "distance_exceeded" ->
                    addAlert(FlightAlertLevel.CRITICAL, "DISTANȚĂ", "Distanța față de Home a depășit limita.")
                "altitude_exceeded" ->
                    addAlert(FlightAlertLevel.CRITICAL, "ALTITUDINE", "Altitudinea a depășit limita.")
                "telemetry_stale_hover", "telemetry_stale_rth" ->
                    addAlert(FlightAlertLevel.CRITICAL, "TELEMETRIE", "Telemetria este învechită.")
                else -> {
                    if (code.startsWith("preflight")) {
                        addAlert(FlightAlertLevel.WARNING, "PREFLIGHT", message)
                    }
                }
            }
        }

        private fun onSafetyDirective(
            directive: SafetyDirective,
            activeExecutor: MissionExecutor,
        ) {
            when (directive) {
                is SafetyDirective.Pause -> {
                    addAlert(alertLevelFor(directive.rule), alertTitleFor(directive.rule), directive.message)
                    activeExecutor.safetyPause()
                }
                is SafetyDirective.Rth -> {
                    addAlert(FlightAlertLevel.CRITICAL, alertTitleFor(directive.rule), directive.message)
                    activeExecutor.safetyRth()
                }
                is SafetyDirective.BatterySwap -> {
                    addAlert(FlightAlertLevel.CRITICAL, "BATERIE", directive.message)
                    activeExecutor.safetyBatterySwap(directive.resumePointIndex)
                }
                is SafetyDirective.Descend -> {
                    descendActive.set(true)
                    addAlert(FlightAlertLevel.CRITICAL, "ALTITUDINE", directive.message)
                    activeExecutor.safetyPause()
                }
            }
        }

        private fun handleControllerEvent(event: DroneEvent) {
            when (event) {
                is DroneEvent.LowBattery ->
                    addAlert(
                        FlightAlertLevel.WARNING,
                        "BATERIE SCĂZUTĂ",
                        String.format(Locale.US, "Baterie %.0f%% (prag %.0f%%).", event.batteryPct, event.thresholdPct),
                    )
                is DroneEvent.SignalLost ->
                    addAlert(
                        FlightAlertLevel.CRITICAL,
                        "SEMNAL PIERDUT",
                        "Semnalul RC a fost pierdut; RTH nativ preia controlul.",
                    )
                is DroneEvent.SignalRestored ->
                    addAlert(FlightAlertLevel.INFO, "SEMNAL RESTABILIT", "Semnalul RC a revenit.")
                is DroneEvent.PilotOverride -> {
                    addAlert(
                        FlightAlertLevel.WARNING,
                        "INTERVENȚIE PILOT",
                        "${event.reason}. Virtual Stick a fost oprit.",
                    )
                    runOnControl {
                        safetyMonitor?.notifyPilotIntervention()
                        executor?.pause()
                    }
                }
                is DroneEvent.ReturnToHomeStarted -> {
                    addAlert(
                        FlightAlertLevel.WARNING,
                        "RTH",
                        if (event.automatic) "RTH pornit automat de dronă." else "RTH pornit.",
                    )
                    runOnControl {
                        safetyMonitor?.notifyPilotIntervention()
                        executor?.safetyRth()
                    }
                }
                is DroneEvent.PhotoRefused ->
                    addAlert(FlightAlertLevel.WARNING, "FOTO REFUZATĂ", event.reason)
                is DroneEvent.Error -> {
                    if (event.code != "virtual_stick_safety_stop") {
                        addAlert(FlightAlertLevel.WARNING, "ALERTĂ DJI", event.message)
                    }
                }
                else -> Unit
            }
        }

        private fun addAlert(
            level: FlightAlertLevel,
            title: String,
            message: String,
        ) {
            val now = System.currentTimeMillis()
            val duration =
                when (level) {
                    FlightAlertLevel.CRITICAL -> CRITICAL_ALERT_DURATION_MS
                    FlightAlertLevel.WARNING -> WARNING_ALERT_DURATION_MS
                    FlightAlertLevel.INFO -> INFO_ALERT_DURATION_MS
                }
            val alert =
                FlightAlert(
                    id = alertSequence.incrementAndGet(),
                    level = level,
                    title = title,
                    message = message,
                    timestampMs = now,
                    expiresAtMs = now + duration,
                )
            _state.update { state ->
                state.copy(alerts = (state.alerts + alert).takeLast(MAX_VISIBLE_ALERTS))
            }
        }

        private fun alertLevelFor(rule: SafetyRule): FlightAlertLevel =
            when (rule) {
                SafetyRule.TELEMETRY_STALE -> FlightAlertLevel.WARNING
                else -> FlightAlertLevel.CRITICAL
            }

        private fun alertTitleFor(rule: SafetyRule): String =
            when (rule) {
                SafetyRule.PILOT_ABORT -> "ABORT"
                SafetyRule.PILOT_RTH -> "RTH"
                SafetyRule.PILOT_OVERRIDE -> "INTERVENȚIE PILOT"
                SafetyRule.SIGNAL_LOST -> "SEMNAL PIERDUT"
                SafetyRule.TELEMETRY_STALE -> "TELEMETRIE"
                SafetyRule.BATTERY_LOW -> "BATERIE"
                SafetyRule.GEOFENCE_BREACH -> "GEOFENCE"
                SafetyRule.ALTITUDE_EXCEEDED -> "ALTITUDINE"
                SafetyRule.DISTANCE_EXCEEDED -> "DISTANȚĂ"
            }

        private fun requestVirtualStickDisableAsync() {
            val activeController = controller ?: return
            viewModelScope.launch(Dispatchers.Default) {
                runCatching { activeController.disableVirtualStick() }
            }
        }

        private fun runOnControl(block: suspend () -> Unit) {
            viewModelScope.launch(controlDispatcher) {
                runCatching { block() }
            }
        }

        private fun ordinalFor(
            plan: MissionPlan,
            nextPointIndex: Int,
            completed: Set<Int>,
            missed: Set<Int>,
        ): Int {
            val sorted = plan.photoPoints.sortedBy { it.index }
            if (sorted.isEmpty()) {
                return 0
            }
            val position = sorted.indexOfFirst { it.index == nextPointIndex }
            if (position >= 0) {
                return position + 1
            }
            if (nextPointIndex > sorted.last().index) {
                return sorted.size
            }
            return (completed.size + missed.size + 1).coerceIn(1, sorted.size)
        }

        private fun batteryFor(
            plan: MissionPlan,
            nextPointIndex: Int,
        ): Int {
            val split =
                plan.batterySplits.firstOrNull { nextPointIndex in it.firstPoint..it.lastPoint }
                    ?: plan.batterySplits.lastOrNull { it.lastPoint < nextPointIndex }
                    ?: plan.batterySplits.firstOrNull()
            return split?.battery ?: 1
        }

        private fun totalBatteriesFor(plan: MissionPlan): Int =
            maxOf(plan.estimates.batteries, plan.batterySplits.maxOfOrNull { it.battery } ?: 1).coerceAtLeast(1)

        private fun fallbackOutcome(activeExecutor: MissionExecutor): FlightOutcome {
            val snapshot = activeExecutor.currentSnapshot()
            return when {
                activeExecutor.currentState() == ExecutorState.DONE && snapshot.missedPointIndices.isEmpty() ->
                    FlightOutcome.COMPLETED
                snapshot.lastConfirmedPointIndex != null -> FlightOutcome.PARTIAL
                else -> FlightOutcome.ABORTED
            }
        }

        private companion object {
            const val UI_REFRESH_PERIOD_MS = 200L
            const val CONTROL_PERIOD_MS = 100L
            const val ALTITUDE_TOLERANCE_M = 0.3
            const val TERMINAL_FALLBACK_DELAY_MS = 2_000L
            const val MAX_VISIBLE_ALERTS = 4
            const val CRITICAL_ALERT_DURATION_MS = 12_000L
            const val WARNING_ALERT_DURATION_MS = 8_000L
            const val INFO_ALERT_DURATION_MS = 5_000L
            val PAUSABLE_STATES =
                setOf(
                    ExecutorState.TAKEOFF,
                    ExecutorState.CLIMB,
                    ExecutorState.GOTO_POINT,
                    ExecutorState.CAPTURE,
                )
            val RTH_ALLOWED_STATES =
                setOf(
                    ExecutorState.TAKEOFF,
                    ExecutorState.CLIMB,
                    ExecutorState.GOTO_POINT,
                    ExecutorState.CAPTURE,
                    ExecutorState.PAUSED,
                )
        }
    }
