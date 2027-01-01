@file:Suppress(
    "CyclomaticComplexMethod",
    "LargeClass",
    "LongMethod",
    "MagicNumber",
    "ReturnCount",
    "TooManyFunctions",
)

package ro.agridrone.drone.dji

import dji.common.battery.BatteryState
import dji.common.camera.SettingsDefinitions
import dji.common.error.DJIError
import dji.common.flightcontroller.FlightControllerState
import dji.common.flightcontroller.LocationCoordinate3D
import dji.common.flightcontroller.simulator.InitializationData
import dji.common.flightcontroller.virtualstick.FlightControlData
import dji.common.flightcontroller.virtualstick.FlightCoordinateSystem
import dji.common.flightcontroller.virtualstick.RollPitchControlMode
import dji.common.flightcontroller.virtualstick.VerticalControlMode
import dji.common.flightcontroller.virtualstick.YawControlMode
import dji.common.gimbal.GimbalState
import dji.common.gimbal.Rotation
import dji.common.gimbal.RotationMode
import dji.common.model.LocationCoordinate2D
import dji.common.remotecontroller.HardwareState
import dji.keysdk.FlightControllerKey
import dji.keysdk.KeyManager
import dji.keysdk.callback.KeyListener
import dji.sdk.base.BaseProduct
import dji.sdk.base.DJIDiagnostics
import dji.sdk.battery.Battery
import dji.sdk.camera.Camera
import dji.sdk.flightcontroller.FlightController
import dji.sdk.gimbal.Gimbal
import dji.sdk.media.MediaFile
import dji.sdk.products.Aircraft
import dji.sdk.remotecontroller.RemoteController
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import ro.agridrone.drone.api.DroneController
import ro.agridrone.drone.api.DroneEvent
import ro.agridrone.drone.api.DroneException
import ro.agridrone.drone.api.DroneInfo
import ro.agridrone.drone.api.NotConnectedException
import ro.agridrone.drone.api.PhotoInfo
import ro.agridrone.drone.api.PhotoRefusedException
import ro.agridrone.drone.api.Telemetry
import ro.agridrone.drone.api.VelocityCommand
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.math.abs

data class DjiRawDiagnostics(
    val timestampMs: Long = 0L,
    val connected: Boolean = false,
    val modelName: String? = null,
    val firmwareVersion: String? = null,
    val flightMode: String? = null,
    val flightModeString: String? = null,
    val isFlying: Boolean? = null,
    val isGoingHome: Boolean? = null,
    val goHomeExecutionState: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val altitudeM: Float? = null,
    val velocityX: Float? = null,
    val velocityY: Float? = null,
    val velocityZ: Float? = null,
    val aircraftHeadDirection: Int? = null,
    val satelliteCount: Int? = null,
    val gpsSignalLevel: String? = null,
    val homeLocationSet: Boolean? = null,
    val homeLatitude: Double? = null,
    val homeLongitude: Double? = null,
    val keyedLatitude: Double? = null,
    val keyedLongitude: Double? = null,
    val keyedHomeLatitude: Double? = null,
    val keyedHomeLongitude: Double? = null,
    val batteryPercent: Int? = null,
    val batteryVoltageMv: Int? = null,
    val batteryCurrentMa: Int? = null,
    val batteryRemainingMah: Int? = null,
    val batteryFullCapacityMah: Int? = null,
    val batteryTemperatureC: Float? = null,
    val lowBatteryWarning: Boolean? = null,
    val seriousLowBatteryWarning: Boolean? = null,
    val batteryThresholdBehavior: String? = null,
    val windWarning: String? = null,
    val maxHeightReached: Boolean? = null,
    val maxRadiusReached: Boolean? = null,
    val imuPreheating: Boolean? = null,
    val landingConfirmationNeeded: Boolean? = null,
    val uplinkSignalLevel: Int? = null,
    val downlinkSignalLevel: Int? = null,
    val gimbalPitchDeg: Float? = null,
    val simulatorActive: Boolean? = null,
    val virtualStickSendCount: Long = 0L,
    val virtualStickLastIntervalMs: Long = 0L,
    val virtualStickMaxJitterMs: Long = 0L,
    val virtualStickSendErrors: Int = 0,
    val virtualStickLastError: String? = null,
    val rcInput: String? = null,
    val diagnostics: List<DjiDiagnosticItem> = emptyList(),
    val recentEvents: List<String> = emptyList(),
    val rawFlightState: String? = null,
)

class DjiMini2Controller(
    private val photoFormatProvider: () -> DjiPhotoFormat = { DjiPhotoFormat.JPEG },
) : DroneController, AutoCloseable {
    private val lock = Any()
    private val _telemetry =
        MutableStateFlow(
            Telemetry(
                timestampMs = System.currentTimeMillis(),
                isConnected = false,
                rcSignalPct = 0,
                batteryPct = 0.0,
            ),
        )
    override val telemetry: StateFlow<Telemetry> = _telemetry.asStateFlow()

    private val _events = MutableSharedFlow<DroneEvent>(extraBufferCapacity = EVENT_BUFFER_CAPACITY)
    override val events: SharedFlow<DroneEvent> = _events.asSharedFlow()

    private val _diagnostics = MutableStateFlow(DjiRawDiagnostics())
    val diagnostics: StateFlow<DjiRawDiagnostics> = _diagnostics.asStateFlow()

    private val commandMutex = Mutex()
    private val photoMutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val virtualStickScheduler: ScheduledExecutorService =
        Executors.newSingleThreadScheduledExecutor { runnable ->
            Thread(runnable, "dji-virtual-stick-10hz").apply { isDaemon = true }
        }

    @Volatile
    private var closed = false
    private var sdkListener: AutoCloseable? = null
    private var product: BaseProduct? = null
    private var flightController: FlightController? = null
    private var battery: Battery? = null
    private var camera: Camera? = null
    private var gimbal: Gimbal? = null
    private var remoteController: RemoteController? = null
    private var latestFlightState: FlightControllerState? = null
    private var latestBatteryState: BatteryState? = null
    private var keyedLocation: LocationCoordinate3D? = null
    private var keyedHomeLocation: LocationCoordinate2D? = null
    private val aircraftLocationKey by lazy {
        FlightControllerKey.create(FlightControllerKey.AIRCRAFT_LOCATION)
    }
    private val homeLocationKey by lazy {
        FlightControllerKey.create(FlightControllerKey.HOME_LOCATION)
    }
    private val aircraftLocationListener =
        KeyListener { _, newValue -> onKeyedLocation(newValue as? LocationCoordinate3D) }
    private val homeLocationListener =
        KeyListener { _, newValue -> onKeyedHomeLocation(newValue as? LocationCoordinate2D) }
    private var eventSnapshot: DjiEventSnapshot? = null
    private var diagnosticsItems: List<DjiDiagnosticItem> = emptyList()
    private var recentEvents = ArrayDeque<String>()
    private var uplinkSignalLevel: Int? = 5
    private var downlinkSignalLevel: Int? = 5
    private var virtualStickEnabled = false
    private var virtualStickLoopActive = false
    private var virtualStickTask: ScheduledFuture<*>? = null
    private var latestVirtualStickCommand = VelocityCommand.ZERO
    private var lastVirtualStickSendNs = 0L
    private var virtualStickSendCount = 0L
    private var virtualStickLastIntervalMs = 0L
    private var virtualStickMaxJitterMs = 0L
    private var virtualStickSendErrors = 0
    private var virtualStickLastError: String? = null
    private var landingCommanded = false
    private var landingConfirmationSent = false
    private var gimbalPitchDeg = 0f
    private var pendingPhotoFile: CompletableDeferred<String>? = null
    private var photoModePrepared = false
    private var configuredPhotoFormat: DjiPhotoFormat? = null
    private var photoSequence = 0
    private var lastFlying: Boolean? = null
    private var lastPausePressed = false
    private var lastGoHomePressed = false
    private var lastRcInput: String? = null

    fun startListening() {
        synchronized(lock) {
            if (sdkListener == null) {
                sdkListener = DjiSdkManager.addProductListener { product -> onProductChanged(product) }
            }
        }
    }

    override suspend fun connect(): Result<DroneInfo> {
        startListening()
        val sdk = DjiSdkState.sdkStatus.value
        if (sdk.registrationState == DjiSdkRegistrationState.ERROR) {
            return Result.failure(DroneException(sdk.message))
        }
        if (sdk.registrationState == DjiSdkRegistrationState.REGISTERED) {
            DjiSdkManager.requestProductReconnect()
            DjiSdkManager.refreshProduct()
        }
        val currentStatus = DjiSdkState.productStatus.value
        if (currentStatus.rejectionMessage != null) {
            return Result.failure(DroneException(currentStatus.rejectionMessage))
        }
        if (!currentStatus.connected || !currentStatus.accepted) {
            val result =
                withTimeoutOrNull(CONNECT_TIMEOUT_MS) {
                    val poller =
                        launch {
                            while (true) {
                                delay(PRODUCT_POLL_MS)
                                DjiSdkManager.refreshProduct()
                            }
                        }
                    combine(
                        DjiSdkState.productStatus,
                        DjiSdkState.sdkStatus,
                    ) { productStatus, sdkStatus -> productStatus to sdkStatus }
                        .first { (productStatus, sdkStatus) ->
                            (productStatus.connected && productStatus.accepted) ||
                                productStatus.rejectionMessage != null ||
                                sdkStatus.registrationState == DjiSdkRegistrationState.ERROR
                        }.also { poller.cancel() }
                }
            if (result == null) {
                return Result.failure(
                    DroneException(
                        "Drona DJI Mini 2 nu a fost detectată. Verifică cablul USB și pornirea RC-N1.",
                    ),
                )
            }
            val (productStatus, sdkStatus) = result
            if (sdkStatus.registrationState == DjiSdkRegistrationState.ERROR) {
                return Result.failure(DroneException(sdkStatus.message))
            }
            if (productStatus.rejectionMessage != null) {
                return Result.failure(DroneException(productStatus.rejectionMessage))
            }
        }
        val status = DjiSdkState.productStatus.value
        if (!status.connected || !status.accepted) {
            return Result.failure(
                DroneException(
                    status.rejectionMessage ?: "Drona DJI Mini 2 nu este conectată.",
                ),
            )
        }
        val currentTelemetry = telemetry.value
        return Result.success(
            DroneInfo(
                model = status.modelName ?: "DJI Mini 2",
                firmwareVersion = status.firmwareVersion ?: "necunoscut",
                serialNumber = "dji-mini2",
                homeLatitude = currentTelemetry.homeLatitude,
                homeLongitude = currentTelemetry.homeLongitude,
                simulated = false,
            ),
        )
    }

    override suspend fun takeOff(): Result<Unit> =
        commandMutex.withLock {
            val fc = synchronized(lock) { flightController } ?: return@withLock Result.failure(NotConnectedException())
            if (telemetry.value.isSignalLost) {
                return@withLock Result.failure(DroneException("Semnalul RC este pierdut."))
            }
            if (telemetry.value.isFlying) {
                return@withLock Result.failure(DroneException("Drona este deja în zbor."))
            }
            val result =
                djiCall("Decolare") { callback ->
                    fc.startTakeoff { error -> callback(error) }
                }
            if (result.isSuccess) {
                synchronized(lock) {
                    landingCommanded = false
                    landingConfirmationSent = false
                    publishTelemetry()
                    publishDiagnostics(System.currentTimeMillis())
                }
            }
            result
        }

    override suspend fun land(): Result<Unit> {
        val connected = synchronized(lock) { flightController != null } && telemetry.value.isConnected
        if (!connected) {
            return Result.failure(NotConnectedException())
        }
        if (telemetry.value.isVirtualStickEnabled) {
            disableVirtualStick()
        }
        val alreadyLanding = telemetry.value.isLanding || synchronized(lock) { landingCommanded }
        if (!telemetry.value.isFlying || alreadyLanding) {
            return Result.success(Unit)
        }
        return commandMutex.withLock {
            val fc = synchronized(lock) { flightController } ?: return@withLock Result.failure(NotConnectedException())
            val result =
                djiCall("Aterizare") { callback ->
                    fc.startLanding { error -> callback(error) }
                }
            if (result.isSuccess) {
                synchronized(lock) {
                    landingCommanded = true
                    landingConfirmationSent = false
                    publishTelemetry()
                    publishDiagnostics(System.currentTimeMillis())
                }
            }
            result
        }
    }

    override suspend fun returnToHome(): Result<Unit> {
        val connected = synchronized(lock) { flightController != null } && telemetry.value.isConnected
        if (!connected) {
            return Result.failure(NotConnectedException())
        }
        if (!telemetry.value.isFlying) {
            return Result.success(Unit)
        }
        if (telemetry.value.isVirtualStickEnabled) {
            disableVirtualStick()
        }
        if (telemetry.value.isReturningHome) {
            return Result.success(Unit)
        }
        return commandMutex.withLock {
            val fc = synchronized(lock) { flightController } ?: return@withLock Result.failure(NotConnectedException())
            val result =
                djiCall("RTH") { callback ->
                    fc.startGoHome { error -> callback(error) }
                }
            if (result.isSuccess) {
                synchronized(lock) {
                    val now = System.currentTimeMillis()
                    if (eventSnapshot?.goingHome != true) {
                        eventSnapshot = (eventSnapshot ?: DjiEventSnapshot()).copy(goingHome = true)
                        recordAndEmitEvent(DroneEvent.ReturnToHomeStarted(automatic = false, timestampMs = now))
                    }
                    publishTelemetry()
                    publishDiagnostics(now)
                }
            }
            result
        }
    }

    override suspend fun enableVirtualStick(): Result<Unit> =
        commandMutex.withLock {
            val fc = synchronized(lock) { flightController } ?: return@withLock Result.failure(NotConnectedException())
            val currentTelemetry = telemetry.value
            if (currentTelemetry.isSignalLost) {
                return@withLock Result.failure(DroneException("Semnalul RC este pierdut."))
            }
            if (currentTelemetry.isReturningHome || currentTelemetry.isLanding) {
                return@withLock Result.failure(DroneException("RTH sau aterizarea este activă."))
            }
            if (synchronized(lock) { virtualStickEnabled }) {
                return@withLock Result.success(Unit)
            }
            fc.setRollPitchControlMode(RollPitchControlMode.VELOCITY)
            fc.setYawControlMode(YawControlMode.ANGULAR_VELOCITY)
            fc.setVerticalControlMode(VerticalControlMode.VELOCITY)
            fc.setRollPitchCoordinateSystem(FlightCoordinateSystem.GROUND)
            val result =
                djiCall("Activare Virtual Stick") { callback ->
                    fc.setVirtualStickModeEnabled(true) { error -> callback(error) }
                }
            if (result.isFailure) {
                return@withLock result
            }
            runCatching { fc.setVirtualStickAdvancedModeEnabled(true) }
            val modesApplied =
                fc.rollPitchControlMode == RollPitchControlMode.VELOCITY &&
                    fc.yawControlMode == YawControlMode.ANGULAR_VELOCITY &&
                    fc.verticalControlMode == VerticalControlMode.VELOCITY &&
                    fc.rollPitchCoordinateSystem == FlightCoordinateSystem.GROUND
            if (!modesApplied) {
                djiCall("Dezactivare Virtual Stick") { callback ->
                    fc.setVirtualStickModeEnabled(false) { error -> callback(error) }
                }
                return@withLock Result.failure(DroneException("Modurile Virtual Stick nu au fost aplicate corect."))
            }
            synchronized(lock) {
                virtualStickEnabled = true
                latestVirtualStickCommand = VelocityCommand.ZERO
                resetVirtualStickStatsLocked()
                startVirtualStickLoopLocked()
                publishTelemetry()
                publishDiagnostics(System.currentTimeMillis())
            }
            Result.success(Unit)
        }

    override suspend fun disableVirtualStick(): Result<Unit> =
        commandMutex.withLock {
            val fc = synchronized(lock) { flightController }
            val wasEnabled =
                synchronized(lock) {
                    val enabled = virtualStickEnabled
                    stopVirtualStickLocallyLocked()
                    publishTelemetry()
                    publishDiagnostics(System.currentTimeMillis())
                    enabled
                }
            if (fc == null) {
                return@withLock if (wasEnabled) {
                    Result.failure(NotConnectedException())
                } else {
                    Result.success(Unit)
                }
            }
            if (!wasEnabled) {
                return@withLock Result.success(Unit)
            }
            djiCall("Dezactivare Virtual Stick") { callback ->
                fc.setVirtualStickModeEnabled(false) { error -> callback(error) }
            }
        }

    override fun sendVelocity(cmd: VelocityCommand) {
        val sanitized = DjiVirtualStickMapper.sanitize(cmd) ?: return
        synchronized(lock) {
            if (!virtualStickEnabled || product == null) {
                return
            }
            latestVirtualStickCommand = sanitized
        }
    }

    override suspend fun setGimbalPitch(deg: Float): Result<Unit> {
        if (!deg.isFinite()) {
            return Result.failure(DroneException("Unghi gimbal invalid."))
        }
        val target = deg.coerceIn(MIN_GIMBAL_PITCH_DEG, MAX_GIMBAL_PITCH_DEG)
        val activeGimbal =
            synchronized(lock) { gimbal }
                ?: return Result.failure(DroneException("Gimbal DJI indisponibil."))
        val rotation =
            Rotation
                .Builder()
                .mode(RotationMode.ABSOLUTE_ANGLE)
                .pitch(target)
                .time(GIMBAL_ROTATION_TIME_S)
                .build()
        val result =
            djiCall("Mișcare gimbal", GIMBAL_COMMAND_TIMEOUT_MS) { callback ->
                activeGimbal.rotate(rotation) { error -> callback(error) }
            }
        if (result.isFailure) {
            return result
        }
        var reached = false
        withTimeoutOrNull(GIMBAL_SETTLE_TIMEOUT_MS) {
            while (abs(telemetry.value.gimbalPitchDeg - target) > GIMBAL_TOLERANCE_DEG) {
                delay(GIMBAL_POLL_MS)
            }
            reached = true
        }
        return if (reached) {
            Result.success(Unit)
        } else {
            Result.failure(
                DroneException(
                    "Gimbalul nu a confirmat unghiul $target° (actual ${telemetry.value.gimbalPitchDeg}°).",
                ),
            )
        }
    }

    override suspend fun shootPhoto(): Result<PhotoInfo> =
        photoMutex.withLock {
            val activeCamera = synchronized(lock) { camera }
            if (activeCamera == null || !telemetry.value.isConnected) {
                return@withLock photoFailure("Camera DJI indisponibilă.")
            }
            val gimbalResult = ensureGimbalForPhoto()
            if (gimbalResult.isFailure) {
                return@withLock photoFailure(gimbalResult.exceptionOrNull()?.message ?: "Gimbalul nu este pregătit.")
            }
            val prepareResult = prepareCameraForPhoto(activeCamera)
            if (prepareResult.isFailure) {
                return@withLock photoFailure(prepareResult.exceptionOrNull()?.message ?: "Camera nu este pregătită.")
            }
            val pending = CompletableDeferred<String>()
            synchronized(lock) {
                pendingPhotoFile?.cancel()
                pendingPhotoFile = pending
            }
            val shootResult =
                djiCall("Fotografiere", PHOTO_COMMAND_TIMEOUT_MS) { callback ->
                    activeCamera.startShootPhoto { error -> callback(error) }
                }
            if (shootResult.isFailure) {
                clearPendingPhoto(pending)
                return@withLock photoFailure(shootResult.exceptionOrNull()?.message ?: "Fotografierea a eșuat.")
            }
            val fileName = withTimeoutOrNull(PHOTO_FILE_TIMEOUT_MS) { pending.await() }
            clearPendingPhoto(pending)
            if (fileName == null) {
                return@withLock photoFailure("Fișierul foto nu a fost confirmat de cameră în timp util.")
            }
            val now = System.currentTimeMillis()
            val currentTelemetry = telemetry.value
            val sequence =
                synchronized(lock) {
                    photoSequence += 1
                    photoSequence
                }
            val photo =
                PhotoInfo(
                    sequenceNumber = sequence,
                    fileName = fileName,
                    timestampMs = now,
                    latitude = currentTelemetry.latitude,
                    longitude = currentTelemetry.longitude,
                    altitudeRelativeM = currentTelemetry.altitudeRelativeM,
                )
            recordAndEmitEvent(DroneEvent.PhotoTaken(photo))
            Result.success(photo)
        }

    suspend fun startSimulator(
        latitude: Double,
        longitude: Double,
    ): Result<Unit> {
        if (!latitude.isFinite() || !longitude.isFinite()) {
            return Result.failure(DroneException("Coordonate simulator invalide."))
        }
        val fc = synchronized(lock) { flightController } ?: return Result.failure(NotConnectedException())
        if (telemetry.value.isFlying) {
            return Result.failure(DroneException("Aterizează înainte de a porni simulatorul DJI."))
        }
        val simulator =
            runCatching { fc.simulator }.getOrNull()
                ?: return Result.failure(DroneException("Simulatorul DJI nu este disponibil."))
        val initialization =
            InitializationData.createInstance(
                LocationCoordinate2D(latitude, longitude),
                SIMULATOR_REFRESH_HZ,
                SIMULATOR_SATELLITE_COUNT,
            )
        val result =
            djiCall("Pornire simulator DJI", SIMULATOR_COMMAND_TIMEOUT_MS) { callback ->
                simulator.start(initialization) { error -> callback(error) }
            }
        synchronized(lock) { publishDiagnostics(System.currentTimeMillis()) }
        return result
    }

    suspend fun stopSimulator(): Result<Unit> {
        val fc = synchronized(lock) { flightController } ?: return Result.failure(NotConnectedException())
        val simulator =
            runCatching { fc.simulator }.getOrNull()
                ?: return Result.failure(DroneException("Simulatorul DJI nu este disponibil."))
        val result =
            djiCall("Oprire simulator DJI", SIMULATOR_COMMAND_TIMEOUT_MS) { callback ->
                simulator.stop { error -> callback(error) }
            }
        synchronized(lock) { publishDiagnostics(System.currentTimeMillis()) }
        return result
    }

    suspend fun setHomeToAircraftCurrentLocation(): Result<Unit> {
        val fc = synchronized(lock) { flightController } ?: return Result.failure(NotConnectedException())
        return djiCall("Setare Home") { callback ->
            fc.setHomeLocationUsingAircraftCurrentLocation { error -> callback(error) }
        }
    }

    override fun close() {
        closed = true
        val fc = synchronized(lock) { flightController }
        val wasEnabled =
            synchronized(lock) {
                val enabled = virtualStickEnabled
                stopVirtualStickLocallyLocked()
                enabled
            }
        if (wasEnabled && fc != null) {
            runCatching { fc.setVirtualStickModeEnabled(false) { _ -> Unit } }
        }
        sdkListener?.close()
        sdkListener = null
        detachProduct()
        scope.cancel()
        virtualStickScheduler.shutdownNow()
    }

    private suspend fun djiCall(
        operation: String,
        timeoutMs: Long = COMMAND_TIMEOUT_MS,
        call: ((DJIError?) -> Unit) -> Unit,
    ): Result<Unit> {
        val outcome =
            withTimeoutOrNull(timeoutMs) {
                suspendCancellableCoroutine<Result<Unit>> { continuation ->
                    call { error ->
                        if (continuation.isActive) {
                            continuation.resume(
                                if (error == null) {
                                    Result.success(Unit)
                                } else {
                                    Result.failure(
                                        DroneException(
                                            "$operation: ${error.description ?: "cod ${error.errorCode}"}",
                                        ),
                                    )
                                },
                            )
                        }
                    }
                }
            }
        return outcome ?: Result.failure(DroneException("$operation: timeout după $timeoutMs ms."))
    }

    private fun photoFailure(message: String): Result<PhotoInfo> {
        recordAndEmitEvent(DroneEvent.PhotoRefused(message, System.currentTimeMillis()))
        return Result.failure(PhotoRefusedException(message))
    }

    private suspend fun ensureGimbalForPhoto(): Result<Unit> {
        if (abs(telemetry.value.gimbalPitchDeg - PHOTO_GIMBAL_PITCH_DEG) <= GIMBAL_TOLERANCE_DEG) {
            return Result.success(Unit)
        }
        return setGimbalPitch(PHOTO_GIMBAL_PITCH_DEG)
    }

    private suspend fun prepareCameraForPhoto(activeCamera: Camera): Result<Unit> {
        val modePrepared = synchronized(lock) { photoModePrepared }
        if (!modePrepared) {
            val modeResult =
                if (activeCamera.isFlatCameraModeSupported) {
                    djiCall("Mod foto", CAMERA_MODE_TIMEOUT_MS) { callback ->
                        activeCamera.setFlatMode(SettingsDefinitions.FlatCameraMode.PHOTO_SINGLE) { error ->
                            callback(error)
                        }
                    }
                } else {
                    val setModeResult =
                        djiCall("Mod foto", CAMERA_MODE_TIMEOUT_MS) { callback ->
                            activeCamera.setMode(SettingsDefinitions.CameraMode.SHOOT_PHOTO) { error ->
                                callback(error)
                            }
                        }
                    if (setModeResult.isFailure) {
                        setModeResult
                    } else {
                        djiCall("Mod foto single", CAMERA_MODE_TIMEOUT_MS) { callback ->
                            activeCamera.setShootPhotoMode(SettingsDefinitions.ShootPhotoMode.SINGLE) { error ->
                                callback(error)
                            }
                        }
                    }
                }
            if (modeResult.isFailure) {
                return modeResult
            }
            synchronized(lock) { photoModePrepared = true }
        }
        val desiredFormat = runCatching { photoFormatProvider() }.getOrDefault(DjiPhotoFormat.JPEG)
        val configuredFormat = synchronized(lock) { configuredPhotoFormat }
        if (configuredFormat != desiredFormat) {
            val djiFormat =
                when (desiredFormat) {
                    DjiPhotoFormat.JPEG -> SettingsDefinitions.PhotoFileFormat.JPEG
                    DjiPhotoFormat.JPEG_DNG -> SettingsDefinitions.PhotoFileFormat.RAW_AND_JPEG
                }
            val formatResult =
                djiCall("Format foto", CAMERA_MODE_TIMEOUT_MS) { callback ->
                    activeCamera.setPhotoFileFormat(djiFormat) { error -> callback(error) }
                }
            if (formatResult.isFailure) {
                return formatResult
            }
            synchronized(lock) { configuredPhotoFormat = desiredFormat }
        }
        return Result.success(Unit)
    }

    private fun clearPendingPhoto(pending: CompletableDeferred<String>) {
        synchronized(lock) {
            if (pendingPhotoFile === pending) {
                pendingPhotoFile = null
            }
        }
    }

    private fun onProductChanged(baseProduct: BaseProduct?) {
        synchronized(lock) {
            detachProductLocked()
            if (baseProduct == null) {
                val now = System.currentTimeMillis()
                if (_telemetry.value.isConnected) {
                    _telemetry.value =
                        _telemetry.value.copy(
                            timestampMs = now,
                            isConnected = false,
                            isSignalLost = true,
                            rcSignalPct = 0,
                            isVirtualStickEnabled = false,
                        )
                    eventSnapshot = eventSnapshot?.copy(signalLost = true)
                    recordAndEmitEvent(DroneEvent.SignalLost(now))
                }
                publishDiagnostics(now)
                return
            }
            if (!baseProduct.isConnected || baseProduct.model != dji.common.product.Model.DJI_MINI_2) {
                publishDiagnostics(System.currentTimeMillis())
                return
            }
            if (baseProduct !is Aircraft) {
                publishDiagnostics(System.currentTimeMillis())
                return
            }
            product = baseProduct
            flightController = baseProduct.flightController
            battery = baseProduct.battery
            camera = baseProduct.camera
            gimbal = baseProduct.gimbal
            remoteController = baseProduct.remoteController
            eventSnapshot = null
            diagnosticsItems = emptyList()
            recentEvents = ArrayDeque()
            uplinkSignalLevel = 5
            downlinkSignalLevel = 5
            latestFlightState = baseProduct.flightController?.state
            lastFlying = latestFlightState?.isFlying
            gimbalPitchDeg = 0f
            landingCommanded = false
            landingConfirmationSent = false
            photoModePrepared = false
            configuredPhotoFormat = null
            lastPausePressed = false
            lastGoHomePressed = false
            attachCallbacksLocked(baseProduct)
            publishTelemetry()
            publishDiagnostics(System.currentTimeMillis())
        }
    }

    private fun attachCallbacksLocked(aircraft: Aircraft) {
        aircraft.flightController?.setStateCallback { state -> onFlightState(state) }
        aircraft.battery?.setStateCallback { state -> onBatteryState(state) }
        aircraft.airLink?.setUplinkSignalQualityCallback { quality ->
            onSignalQuality(uplink = true, quality = quality)
        }
        aircraft.airLink?.setDownlinkSignalQualityCallback { quality ->
            onSignalQuality(uplink = false, quality = quality)
        }
        aircraft.setDiagnosticsInformationCallback { diagnostics -> onDiagnostics(diagnostics) }
        camera?.setMediaFileCallback { file -> onNewMediaFile(file) }
        gimbal?.setStateCallback { state -> onGimbalState(state) }
        remoteController?.setHardwareStateCallback { state -> onHardwareState(state) }
        attachKeyedLocationListenersLocked()
    }

    private fun attachKeyedLocationListenersLocked() {
        runCatching {
            val keyManager = KeyManager.getInstance()
            keyManager.addListener(aircraftLocationKey, aircraftLocationListener)
            keyManager.addListener(homeLocationKey, homeLocationListener)
        }
    }

    private fun detachKeyedLocationListenersLocked() {
        keyedLocation = null
        keyedHomeLocation = null
        runCatching {
            val keyManager = KeyManager.getInstance()
            keyManager.removeListener(aircraftLocationListener)
            keyManager.removeListener(homeLocationListener)
        }
    }

    private fun detachProduct() {
        synchronized(lock) {
            detachProductLocked()
        }
    }

    private fun detachProductLocked() {
        val currentFlightController = flightController
        val currentBattery = battery
        val currentProduct = product
        runCatching { currentFlightController?.setStateCallback(null) }
        runCatching { currentBattery?.setStateCallback(null) }
        runCatching { currentProduct?.setDiagnosticsInformationCallback(null) }
        runCatching { camera?.setMediaFileCallback(null) }
        runCatching { gimbal?.setStateCallback(null) }
        runCatching { remoteController?.setHardwareStateCallback(null) }
        runCatching { (currentProduct as? Aircraft)?.airLink?.setUplinkSignalQualityCallback { _ -> Unit } }
        runCatching { (currentProduct as? Aircraft)?.airLink?.setDownlinkSignalQualityCallback { _ -> Unit } }
        detachKeyedLocationListenersLocked()
        pendingPhotoFile?.completeExceptionally(DroneException("Drona s-a deconectat în timpul fotografierii."))
        pendingPhotoFile = null
        stopVirtualStickLocallyLocked()
        flightController = null
        battery = null
        camera = null
        gimbal = null
        remoteController = null
        product = null
        latestFlightState = null
        latestBatteryState = null
        landingCommanded = false
        landingConfirmationSent = false
        gimbalPitchDeg = 0f
        photoModePrepared = false
        configuredPhotoFormat = null
        lastFlying = null
        lastPausePressed = false
        lastGoHomePressed = false
        lastRcInput = null
    }

    private fun onFlightState(state: FlightControllerState) {
        var confirmLandingController: FlightController? = null
        synchronized(lock) {
            if (product == null) {
                return
            }
            latestFlightState = state
            val now = System.currentTimeMillis()
            if (lastFlying == true && !state.isFlying) {
                landingCommanded = false
                landingConfirmationSent = false
            }
            lastFlying = state.isFlying
            processEventMapping(now)
            val landingPhase =
                landingCommanded ||
                    state.isGoingHome ||
                    DjiSdkFlightStateSource(state).isLandingMode
            if (landingPhase && state.isLandingConfirmationNeeded && !landingConfirmationSent) {
                landingConfirmationSent = true
                confirmLandingController = flightController
            }
            publishTelemetry()
            publishDiagnostics(now)
        }
        val controller = confirmLandingController
        if (controller != null && !closed) {
            scope.launch {
                val result =
                    djiCall("Confirmare aterizare", COMMAND_TIMEOUT_MS) { callback ->
                        controller.confirmLanding { error -> callback(error) }
                    }
                if (result.isFailure) {
                    synchronized(lock) {
                        landingConfirmationSent = false
                        virtualStickLastError = result.exceptionOrNull()?.message
                    }
                }
            }
        }
    }

    private fun onNewMediaFile(file: MediaFile) {
        val fileName = runCatching { file.fileName }.getOrNull()?.takeIf { it.isNotBlank() } ?: return
        val pending = synchronized(lock) { pendingPhotoFile }
        if (pending != null && pending.isActive) {
            pending.complete(fileName)
        }
    }

    private fun onGimbalState(state: GimbalState) {
        val pitch = runCatching { state.attitudeInDegrees.pitch }.getOrNull() ?: return
        synchronized(lock) {
            if (product == null) {
                return
            }
            gimbalPitchDeg = pitch
            publishTelemetry()
            publishDiagnostics(System.currentTimeMillis())
        }
    }

    @Suppress("NestedBlockDepth")
    private fun onHardwareState(state: HardwareState) {
        val left = state.leftStick
        val right = state.rightStick
        val stickMoved =
            maxOf(
                abs(left?.horizontalPosition ?: 0),
                abs(left?.verticalPosition ?: 0),
                abs(right?.horizontalPosition ?: 0),
                abs(right?.verticalPosition ?: 0),
            ) > STICK_OVERRIDE_THRESHOLD
        val pausePressed = runCatching { state.pauseButton?.isClicked == true }.getOrDefault(false)
        val goHomePressed = runCatching { state.goHomeButton?.isClicked == true }.getOrDefault(false)
        var controllerToDisable: FlightController? = null
        synchronized(lock) {
            val pauseEdge = pausePressed && !lastPausePressed
            val goHomeEdge = goHomePressed && !lastGoHomePressed
            lastPausePressed = pausePressed
            lastGoHomePressed = goHomePressed
            lastRcInput =
                if (stickMoved || pausePressed || goHomePressed) {
                    "L(${left?.horizontalPosition},${left?.verticalPosition}) " +
                        "R(${right?.horizontalPosition},${right?.verticalPosition}) " +
                        "pause=$pausePressed goHome=$goHomePressed"
                } else {
                    null
                }
            if (product == null || !virtualStickEnabled) {
                return
            }
            val reason =
                when {
                    stickMoved -> "Joystick RC mișcat"
                    pauseEdge -> "Buton Pause RC apăsat"
                    goHomeEdge -> "Buton RTH RC apăsat"
                    else -> null
                }
            if (reason != null) {
                controllerToDisable = flightController
                stopVirtualStickLocallyLocked()
                val now = System.currentTimeMillis()
                recordAndEmitEvent(DroneEvent.PilotOverride(reason, now))
                publishTelemetry()
                publishDiagnostics(now)
            }
        }
        controllerToDisable?.let { requestDeviceVirtualStickDisable(it) }
    }

    private fun onKeyedLocation(location: LocationCoordinate3D?) {
        synchronized(lock) {
            if (product == null || location == null) {
                return
            }
            keyedLocation = location
            publishTelemetry()
            publishDiagnostics(System.currentTimeMillis())
        }
    }

    private fun onKeyedHomeLocation(location: LocationCoordinate2D?) {
        synchronized(lock) {
            if (product == null || location == null) {
                return
            }
            keyedHomeLocation = location
            publishTelemetry()
            publishDiagnostics(System.currentTimeMillis())
        }
    }

    private fun onBatteryState(state: BatteryState) {
        synchronized(lock) {
            if (product == null) {
                return
            }
            latestBatteryState = state
            processEventMapping(System.currentTimeMillis())
            publishTelemetry()
            publishDiagnostics(System.currentTimeMillis())
        }
    }

    private fun onSignalQuality(
        uplink: Boolean,
        quality: Int,
    ) {
        synchronized(lock) {
            if (product == null) {
                return
            }
            val clamped = quality.coerceIn(0, MAX_SIGNAL_LEVEL)
            if (uplink) {
                uplinkSignalLevel = clamped
            } else {
                downlinkSignalLevel = clamped
            }
            processEventMapping(System.currentTimeMillis())
            publishTelemetry()
            publishDiagnostics(System.currentTimeMillis())
        }
    }

    private fun onDiagnostics(diagnostics: List<DJIDiagnostics>?) {
        synchronized(lock) {
            if (product == null) {
                return
            }
            diagnosticsItems =
                diagnostics.orEmpty().map { diagnostic ->
                    DjiDiagnosticItem(
                        type = diagnostic.type?.name ?: "UNKNOWN",
                        code = diagnostic.code,
                        subCode = diagnostic.subCode,
                        reason = diagnostic.reason.orEmpty(),
                        solution = diagnostic.solution,
                    )
                }
            val now = System.currentTimeMillis()
            processEventMapping(now)
            publishDiagnostics(now)
        }
    }

    private fun processEventMapping(timestampMs: Long) {
        val mapping =
            DjiEventMapper.map(
                previous = eventSnapshot,
                input =
                    DjiEventInput(
                        flightState = latestFlightState?.let(::DjiSdkFlightStateSource),
                        batteryPct = latestBatteryState?.chargeRemainingInPercent?.toDouble(),
                        signalLevel = effectiveSignalLevel(),
                        diagnostics = diagnosticsItems,
                        timestampMs = timestampMs,
                    ),
            )
        eventSnapshot = mapping.snapshot
        mapping.events.forEach { event -> recordAndEmitEvent(event) }
        val state = latestFlightState
        val source = state?.let(::DjiSdkFlightStateSource)
        val safetyEvent =
            mapping.events.any { event ->
                event is DroneEvent.LowBattery ||
                    event is DroneEvent.SignalLost ||
                    event is DroneEvent.ReturnToHomeStarted ||
                    event is DroneEvent.Landed
            }
        val returningOrLanding = source?.isReturningHome == true || source?.isLandingMode == true
        if (virtualStickEnabled && (safetyEvent || returningOrLanding)) {
            stopVirtualStickForSafetyLocked(
                if (safetyEvent) "Eveniment de siguranță DJI" else "RTH sau aterizare activă",
            )
        }
    }

    private fun stopVirtualStickForSafetyLocked(reason: String) {
        if (!virtualStickEnabled) {
            return
        }
        val controller = flightController
        stopVirtualStickLocallyLocked()
        val now = System.currentTimeMillis()
        recordAndEmitEvent(
            DroneEvent.Error(
                code = "virtual_stick_safety_stop",
                message = "Virtual Stick oprit automat: $reason",
                timestampMs = now,
            ),
        )
        publishTelemetry()
        publishDiagnostics(now)
        if (controller != null) {
            requestDeviceVirtualStickDisable(controller)
        }
    }

    private fun requestDeviceVirtualStickDisable(controller: FlightController) {
        if (closed) {
            return
        }
        scope.launch {
            val result =
                djiCall("Dezactivare Virtual Stick (siguranță)", COMMAND_TIMEOUT_MS) { callback ->
                    controller.setVirtualStickModeEnabled(false) { error -> callback(error) }
                }
            if (result.isFailure) {
                synchronized(lock) {
                    virtualStickLastError = result.exceptionOrNull()?.message
                }
            }
        }
    }

    private fun resetVirtualStickStatsLocked() {
        lastVirtualStickSendNs = 0L
        virtualStickSendCount = 0L
        virtualStickLastIntervalMs = 0L
        virtualStickMaxJitterMs = 0L
        virtualStickSendErrors = 0
        virtualStickLastError = null
    }

    private fun startVirtualStickLoopLocked() {
        virtualStickTask?.cancel(false)
        virtualStickTask = null
        virtualStickLoopActive = true
        virtualStickTask =
            virtualStickScheduler.scheduleAtFixedRate(
                ::sendVirtualStickTick,
                0L,
                VIRTUAL_STICK_PERIOD_MS,
                TimeUnit.MILLISECONDS,
            )
    }

    private fun stopVirtualStickLocallyLocked() {
        virtualStickEnabled = false
        virtualStickLoopActive = false
        virtualStickTask?.cancel(false)
        virtualStickTask = null
        latestVirtualStickCommand = VelocityCommand.ZERO
        lastVirtualStickSendNs = 0L
    }

    private fun sendVirtualStickTick() {
        val controller: FlightController
        val command: VelocityCommand
        synchronized(lock) {
            if (closed || !virtualStickEnabled || !virtualStickLoopActive) {
                return
            }
            controller = flightController ?: return
            command = latestVirtualStickCommand
        }
        val setpoint = DjiVirtualStickMapper.toSetpoint(command)
        val sentAtNs = System.nanoTime()
        val result =
            runCatching {
                controller.sendVirtualStickFlightControlData(
                    FlightControlData(
                        setpoint.pitch,
                        setpoint.roll,
                        setpoint.yaw,
                        setpoint.verticalThrottle,
                    ),
                ) { error -> onVirtualStickSendResult(error) }
            }
        if (result.isSuccess) {
            synchronized(lock) {
                if (!virtualStickEnabled) {
                    return
                }
                virtualStickSendCount += 1
                val previous = lastVirtualStickSendNs
                if (previous != 0L) {
                    val intervalMs = (sentAtNs - previous) / NANOS_PER_MILLI
                    virtualStickLastIntervalMs = intervalMs
                    val jitterMs = abs(intervalMs - VIRTUAL_STICK_PERIOD_MS)
                    if (jitterMs > virtualStickMaxJitterMs) {
                        virtualStickMaxJitterMs = jitterMs
                    }
                }
                lastVirtualStickSendNs = sentAtNs
            }
        } else {
            synchronized(lock) {
                virtualStickSendErrors += 1
                virtualStickLastError = result.exceptionOrNull()?.message ?: "Trimitere Virtual Stick eșuată"
            }
        }
    }

    private fun onVirtualStickSendResult(error: DJIError?) {
        if (error == null) {
            return
        }
        synchronized(lock) {
            virtualStickSendErrors += 1
            virtualStickLastError = error.description ?: error.toString()
        }
    }

    private fun recordAndEmitEvent(event: DroneEvent) {
        synchronized(lock) {
            if (recentEvents.size >= MAX_RECENT_EVENTS) {
                recentEvents.removeFirst()
            }
            recentEvents.addLast(
                "${event.timestampMs} ${event.javaClass.simpleName} ${describeEvent(event)}",
            )
        }
        _events.tryEmit(event)
    }

    private fun describeEvent(event: DroneEvent): String =
        when (event) {
            is DroneEvent.LowBattery ->
                String.format(
                    Locale.US,
                    "battery=%.1f%% threshold=%.1f%%",
                    event.batteryPct,
                    event.thresholdPct,
                )
            is DroneEvent.Error -> "${event.code}: ${event.message}"
            is DroneEvent.ReturnToHomeStarted -> "automatic=${event.automatic}"
            is DroneEvent.SignalLost -> "signal lost"
            is DroneEvent.SignalRestored -> "signal restored"
            else -> event.toString()
        }

    private fun effectiveSignalLevel(): Int? {
        val levels = listOfNotNull(uplinkSignalLevel, downlinkSignalLevel)
        return if (levels.isEmpty()) null else levels.min()
    }

    private fun publishTelemetry() {
        val currentProduct = product ?: return
        val now = System.currentTimeMillis()
        val signalLevel = effectiveSignalLevel()
        val signalPct = (signalLevel ?: 0) * PERCENT_PER_SIGNAL_LEVEL
        val context =
            DjiTelemetryContext(
                timestampMs = now,
                connected = currentProduct.isConnected,
                virtualStickEnabled = virtualStickEnabled,
                landing = landingCommanded,
                signalLost = signalLevel != null && signalLevel <= 0,
                rcSignalPct = signalPct,
                gimbalPitchDeg = gimbalPitchDeg,
            )
        _telemetry.value =
            DjiTelemetryMapper.map(
                flightState =
                    latestFlightState?.let { state ->
                        DjiSdkFlightStateSource(state, keyedLocation, keyedHomeLocation)
                    },
                batteryState = latestBatteryState?.let(::DjiSdkBatteryStateSource),
                context = context,
            )
    }

    private fun publishDiagnostics(nowMs: Long) {
        val state = latestFlightState
        val batteryState = latestBatteryState
        val location = state?.aircraftLocation
        val home = state?.homeLocation
        val currentProduct = product
        _diagnostics.value =
            DjiRawDiagnostics(
                timestampMs = nowMs,
                connected = currentProduct?.isConnected == true,
                modelName = currentProduct?.model?.displayName ?: currentProduct?.model?.name,
                firmwareVersion = currentProduct?.firmwarePackageVersion,
                flightMode = state?.flightMode?.name,
                flightModeString = state?.flightModeString,
                isFlying = state?.isFlying,
                isGoingHome = state?.isGoingHome,
                goHomeExecutionState = state?.goHomeExecutionState?.name,
                latitude = location?.latitude,
                longitude = location?.longitude,
                altitudeM = location?.altitude,
                velocityX = state?.velocityX,
                velocityY = state?.velocityY,
                velocityZ = state?.velocityZ,
                aircraftHeadDirection = state?.aircraftHeadDirection,
                satelliteCount = state?.satelliteCount,
                gpsSignalLevel = state?.gpsSignalLevel?.name,
                homeLocationSet = state?.isHomeLocationSet,
                homeLatitude = home?.latitude,
                homeLongitude = home?.longitude,
                keyedLatitude = keyedLocation?.latitude,
                keyedLongitude = keyedLocation?.longitude,
                keyedHomeLatitude = keyedHomeLocation?.latitude,
                keyedHomeLongitude = keyedHomeLocation?.longitude,
                batteryPercent = batteryState?.chargeRemainingInPercent,
                batteryVoltageMv = batteryState?.voltage,
                batteryCurrentMa = batteryState?.current,
                batteryRemainingMah = batteryState?.chargeRemaining,
                batteryFullCapacityMah = batteryState?.fullChargeCapacity,
                batteryTemperatureC = batteryState?.temperature,
                lowBatteryWarning = state?.isLowerThanBatteryWarningThreshold,
                seriousLowBatteryWarning = state?.isLowerThanSeriousBatteryWarningThreshold,
                batteryThresholdBehavior = state?.batteryThresholdBehavior?.name,
                windWarning = state?.flightWindWarning?.name,
                maxHeightReached = state?.hasReachedMaxFlightHeight(),
                maxRadiusReached = state?.hasReachedMaxFlightRadius(),
                imuPreheating = state?.isIMUPreheating,
                landingConfirmationNeeded = state?.isLandingConfirmationNeeded,
                uplinkSignalLevel = uplinkSignalLevel,
                downlinkSignalLevel = downlinkSignalLevel,
                gimbalPitchDeg = gimbalPitchDeg,
                simulatorActive =
                    runCatching { flightController?.simulator?.isSimulatorActive }.getOrNull(),
                virtualStickSendCount = virtualStickSendCount,
                virtualStickLastIntervalMs = virtualStickLastIntervalMs,
                virtualStickMaxJitterMs = virtualStickMaxJitterMs,
                virtualStickSendErrors = virtualStickSendErrors,
                virtualStickLastError = virtualStickLastError,
                rcInput = lastRcInput,
                diagnostics = diagnosticsItems,
                recentEvents = recentEvents.toList(),
                rawFlightState = state?.toString(),
            )
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 15_000L
        const val PRODUCT_POLL_MS = 1_000L
        const val EVENT_BUFFER_CAPACITY = 64
        const val MAX_RECENT_EVENTS = 30
        const val MAX_SIGNAL_LEVEL = 5
        const val PERCENT_PER_SIGNAL_LEVEL = 20
        const val COMMAND_TIMEOUT_MS = 12_000L
        const val CAMERA_MODE_TIMEOUT_MS = 8_000L
        const val PHOTO_COMMAND_TIMEOUT_MS = 15_000L
        const val PHOTO_FILE_TIMEOUT_MS = 12_000L
        const val GIMBAL_COMMAND_TIMEOUT_MS = 8_000L
        const val GIMBAL_SETTLE_TIMEOUT_MS = 5_000L
        const val GIMBAL_POLL_MS = 50L
        const val GIMBAL_TOLERANCE_DEG = 2.0f
        const val MIN_GIMBAL_PITCH_DEG = -90f
        const val MAX_GIMBAL_PITCH_DEG = 30f
        const val PHOTO_GIMBAL_PITCH_DEG = -90f
        const val GIMBAL_ROTATION_TIME_S = 1.0
        const val VIRTUAL_STICK_PERIOD_MS = 100L
        const val NANOS_PER_MILLI = 1_000_000L
        const val STICK_OVERRIDE_THRESHOLD = 100
        const val SIMULATOR_REFRESH_HZ = 10
        const val SIMULATOR_SATELLITE_COUNT = 12
        const val SIMULATOR_COMMAND_TIMEOUT_MS = 15_000L
    }
}
