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
import dji.common.flightcontroller.FlightControllerState
import dji.common.flightcontroller.LocationCoordinate3D
import dji.common.model.LocationCoordinate2D
import dji.keysdk.FlightControllerKey
import dji.keysdk.KeyManager
import dji.keysdk.callback.KeyListener
import dji.sdk.base.BaseProduct
import dji.sdk.base.DJIDiagnostics
import dji.sdk.battery.Battery
import dji.sdk.flightcontroller.FlightController
import dji.sdk.products.Aircraft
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
import kotlinx.coroutines.withTimeoutOrNull
import ro.agridrone.drone.api.DroneController
import ro.agridrone.drone.api.DroneEvent
import ro.agridrone.drone.api.DroneException
import ro.agridrone.drone.api.DroneInfo
import ro.agridrone.drone.api.PhotoInfo
import ro.agridrone.drone.api.Telemetry
import ro.agridrone.drone.api.VelocityCommand
import java.util.Locale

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
    val diagnostics: List<DjiDiagnosticItem> = emptyList(),
    val recentEvents: List<String> = emptyList(),
    val rawFlightState: String? = null,
)

class DjiMini2Controller : DroneController, AutoCloseable {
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

    private var sdkListener: AutoCloseable? = null
    private var product: BaseProduct? = null
    private var flightController: FlightController? = null
    private var battery: Battery? = null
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
    private var landingCommanded = false
    private var gimbalPitchDeg = 0f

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

    override suspend fun takeOff(): Result<Unit> = notImplemented("decolare")

    override suspend fun land(): Result<Unit> = notImplemented("aterizare")

    override suspend fun returnToHome(): Result<Unit> = notImplemented("RTH")

    override suspend fun enableVirtualStick(): Result<Unit> = notImplemented("Virtual Stick")

    override suspend fun disableVirtualStick(): Result<Unit> = notImplemented("Virtual Stick")

    override fun sendVelocity(cmd: VelocityCommand): Unit = Unit

    override suspend fun setGimbalPitch(deg: Float): Result<Unit> = notImplemented("gimbal")

    override suspend fun shootPhoto(): Result<PhotoInfo> = notImplemented("fotografie")

    override fun close() {
        sdkListener?.close()
        sdkListener = null
        detachProduct()
    }

    private fun <T> notImplemented(operation: String): Result<T> =
        Result.failure(DroneException("Comanda DJI «$operation» va fi implementată în pasul D10."))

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
            eventSnapshot = null
            diagnosticsItems = emptyList()
            recentEvents = ArrayDeque()
            uplinkSignalLevel = 5
            downlinkSignalLevel = 5
            latestFlightState = baseProduct.flightController?.state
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
        runCatching { (currentProduct as? Aircraft)?.airLink?.setUplinkSignalQualityCallback { _ -> Unit } }
        runCatching { (currentProduct as? Aircraft)?.airLink?.setDownlinkSignalQualityCallback { _ -> Unit } }
        detachKeyedLocationListenersLocked()
        flightController = null
        battery = null
        product = null
        latestFlightState = null
        latestBatteryState = null
        virtualStickEnabled = false
        landingCommanded = false
    }

    private fun onFlightState(state: FlightControllerState) {
        synchronized(lock) {
            if (product == null) {
                return
            }
            latestFlightState = state
            processEventMapping(System.currentTimeMillis())
            publishTelemetry()
            publishDiagnostics(System.currentTimeMillis())
        }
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
    }
}
