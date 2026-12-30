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
import ro.agridrone.drone.dji.DjiMini2Controller
import ro.agridrone.drone.dji.DjiProductStatus
import ro.agridrone.drone.dji.DjiRawDiagnostics
import ro.agridrone.drone.dji.DjiSdkManager
import ro.agridrone.drone.dji.DjiSdkRegistrationState
import ro.agridrone.drone.dji.DjiSdkStatus
import ro.agridrone.droneapp.CrashLogger
import javax.inject.Inject

@HiltViewModel
class DjiDiagnosticViewModel
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val controller: DjiMini2Controller,
    ) : ViewModel() {
        val sdkStatus: StateFlow<DjiSdkStatus> = DjiSdkManager.sdkStatus
        val productStatus: StateFlow<DjiProductStatus> = DjiSdkManager.productStatus
        val diagnostics: StateFlow<DjiRawDiagnostics> = controller.diagnostics
        val telemetry = controller.telemetry

        private val _connectionMessage = MutableStateFlow<String?>(null)
        val connectionMessage: StateFlow<String?> = _connectionMessage.asStateFlow()

        private val _lastCrash = MutableStateFlow(CrashLogger.lastCrash(context))
        val lastCrash: StateFlow<String?> = _lastCrash.asStateFlow()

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
            DjiSdkManager.retryRegistration(context)
        }

        fun clearCrash() {
            CrashLogger.clear(context)
            _lastCrash.value = null
        }

        fun connect() {
            viewModelScope.launch {
                val result = controller.connect()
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
    }
