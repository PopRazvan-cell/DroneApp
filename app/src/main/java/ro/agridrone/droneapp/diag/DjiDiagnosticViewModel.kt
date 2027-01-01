package ro.agridrone.droneapp.diag

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import ro.agridrone.drone.api.Telemetry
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

        private var controller: DjiMini2Controller? = null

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
