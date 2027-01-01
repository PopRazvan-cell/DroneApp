package ro.agridrone.droneapp.diag

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import ro.agridrone.drone.api.Telemetry
import ro.agridrone.drone.api.VelocityCommand
import ro.agridrone.drone.dji.DjiMini2Controller
import ro.agridrone.drone.dji.DjiProductStatus
import ro.agridrone.drone.dji.DjiRawDiagnostics
import ro.agridrone.drone.dji.DjiSdkManager
import ro.agridrone.drone.dji.DjiSdkRegistrationState
import ro.agridrone.drone.dji.DjiSdkState
import ro.agridrone.drone.dji.DjiSdkStatus
import ro.agridrone.drone.dji.DjiUsbLink
import ro.agridrone.drone.dji.video.DjiVideoMonitor
import ro.agridrone.drone.dji.video.DjiVideoStatus
import ro.agridrone.droneapp.CrashLogger
import javax.inject.Inject
import javax.inject.Provider

@Suppress("TooManyFunctions")
@HiltViewModel
class DjiDiagnosticViewModel
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val controllerProvider: Provider<DjiMini2Controller>,
    ) : ViewModel() {
        val sdkStatus: StateFlow<DjiSdkStatus> = DjiSdkState.sdkStatus
        val productStatus: StateFlow<DjiProductStatus> = DjiSdkState.productStatus
        val videoStatus: StateFlow<DjiVideoStatus> = DjiVideoMonitor.status

        private val _diagnostics = MutableStateFlow(DjiRawDiagnostics())
        val diagnostics: StateFlow<DjiRawDiagnostics> = _diagnostics.asStateFlow()

        private val _telemetry =
            MutableStateFlow(
                Telemetry(
                    timestampMs = System.currentTimeMillis(),
                    isConnected = false,
                    rcSignalPct = 0,
                    batteryPct = 0.0,
                ),
            )
        val telemetry: StateFlow<Telemetry> = _telemetry.asStateFlow()

        private val _connectionMessage = MutableStateFlow<String?>(null)
        val connectionMessage: StateFlow<String?> = _connectionMessage.asStateFlow()

        private val _lastCrash = MutableStateFlow(CrashLogger.lastCrash(context))
        val lastCrash: StateFlow<String?> = _lastCrash.asStateFlow()

        private val _actionMessage = MutableStateFlow<String?>(null)
        val actionMessage: StateFlow<String?> = _actionMessage.asStateFlow()

        private var controller: DjiMini2Controller? = null
        private var velocityPulseJob: Job? = null

        init {
            viewModelScope.launch {
                sdkStatus.collect { status ->
                    if (status.registrationState == DjiSdkRegistrationState.REGISTERED ||
                        status.registrationState == DjiSdkRegistrationState.ERROR
                    ) {
                        CrashLogger.endOperation(context)
                    }
                }
            }
        }

        fun startSdk() {
            _connectionMessage.value = "Se pornește SDK DJI..."
            CrashLogger.beginOperation(context, "pornire SDK DJI")
            ensureController().startListening()
            DjiSdkManager.retryRegistration(context)
        }

        fun clearCrash() {
            CrashLogger.clear(context)
            _lastCrash.value = null
        }

        fun connect() {
            val usb = DjiUsbLink.status(context)
            if (usb.accessory != null && !usb.permissionGranted) {
                DjiUsbLink.requestPermission(context)
                _connectionMessage.value = "Permite accesul la telecomandă, apoi apasă din nou „Conectează”."
                return
            }
            if (usb.accessory != null && !productStatus.value.connected) {
                DjiUsbLink.notifySdk(context)
            }
            _connectionMessage.value = "Se caută drona..."
            viewModelScope.launch {
                val result = ensureController().connect()
                _connectionMessage.value =
                    result.fold(
                        onSuccess = { info ->
                            "Conectat: ${info.model} (${info.firmwareVersion})"
                        },
                        onFailure = { error ->
                            "Eroare conectare: ${error.message ?: error.javaClass.simpleName}"
                        },
                    )
            }
        }

        fun takeOff() = runAction("Decolare") { ensureController().takeOff() }

        fun land() = runAction("Aterizare") { ensureController().land() }

        fun returnToHome() = runAction("RTH") { ensureController().returnToHome() }

        fun enableVirtualStick() = runAction("Activare Virtual Stick") { ensureController().enableVirtualStick() }

        fun disableVirtualStick() = runAction("Oprire Virtual Stick") { ensureController().disableVirtualStick() }

        fun setGimbalDown() = runAction("Gimbal -90°") { ensureController().setGimbalPitch(GIMBAL_DOWN_DEG) }

        fun setHomeToCurrentLocation() {
            runAction("Setare Home") { ensureController().setHomeToAircraftCurrentLocation() }
        }

        fun startSimulator() {
            val current = telemetry.value
            val latitude =
                when {
                    current.homeRecorded -> current.homeLatitude
                    current.latitude != 0.0 || current.longitude != 0.0 -> current.latitude
                    else -> DEFAULT_SIMULATOR_LATITUDE
                }
            val longitude =
                when {
                    current.homeRecorded -> current.homeLongitude
                    current.latitude != 0.0 || current.longitude != 0.0 -> current.longitude
                    else -> DEFAULT_SIMULATOR_LONGITUDE
                }
            runAction("Pornire simulator DJI") { ensureController().startSimulator(latitude, longitude) }
        }

        fun stopSimulator() = runAction("Oprire simulator DJI") { ensureController().stopSimulator() }

        fun shootPhoto() {
            _actionMessage.value = "Fotografie: se execută..."
            viewModelScope.launch {
                val result = ensureController().shootPhoto()
                _actionMessage.value =
                    result.fold(
                        onSuccess = { photo ->
                            "OK Foto: ${photo.fileName} (secvența ${photo.sequenceNumber})"
                        },
                        onFailure = { error ->
                            "Eroare Foto: ${error.message ?: error.javaClass.simpleName}"
                        },
                    )
            }
        }

        fun pulseVelocity(
            northMs: Double = 0.0,
            eastMs: Double = 0.0,
            downMs: Double = 0.0,
            yawRateDegS: Double = 0.0,
            label: String,
        ) {
            val activeController = ensureController()
            if (!telemetry.value.isVirtualStickEnabled) {
                _actionMessage.value = "Activează Virtual Stick înainte de pulsul «$label»."
                return
            }
            velocityPulseJob?.cancel()
            velocityPulseJob =
                viewModelScope.launch {
                    activeController.sendVelocity(
                        VelocityCommand(
                            northMs = northMs,
                            eastMs = eastMs,
                            downMs = downMs,
                            yawRateDegS = yawRateDegS,
                        ),
                    )
                    _actionMessage.value = "Puls «$label» activ ${VELOCITY_PULSE_MS} ms..."
                    delay(VELOCITY_PULSE_MS)
                    activeController.sendVelocity(VelocityCommand.ZERO)
                    _actionMessage.value = "Puls «$label» terminat; drona revine la hover."
                }
        }

        private fun runAction(
            label: String,
            block: suspend () -> Result<Unit>,
        ) {
            _actionMessage.value = "$label: se execută..."
            viewModelScope.launch {
                val result = block()
                _actionMessage.value =
                    result.fold(
                        onSuccess = { "OK: $label" },
                        onFailure = { error ->
                            "Eroare $label: ${error.message ?: error.javaClass.simpleName}"
                        },
                    )
            }
        }

        private companion object {
            const val DEFAULT_SIMULATOR_LATITUDE = 44.4268
            const val DEFAULT_SIMULATOR_LONGITUDE = 26.1025
            const val VELOCITY_PULSE_MS = 1_500L
            const val GIMBAL_DOWN_DEG = -90f
        }

        private fun ensureController(): DjiMini2Controller {
            val existing = controller
            if (existing != null) {
                return existing
            }
            val created = controllerProvider.get()
            controller = created
            viewModelScope.launch {
                created.diagnostics.collect { value -> _diagnostics.value = value }
            }
            viewModelScope.launch {
                created.telemetry.collect { value -> _telemetry.value = value }
            }
            return created
        }
    }
