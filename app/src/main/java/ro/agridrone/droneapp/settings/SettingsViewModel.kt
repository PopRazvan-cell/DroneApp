package ro.agridrone.droneapp.settings

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import ro.agridrone.drone.dji.DjiPhotoFormat
import javax.inject.Inject

data class SettingsUiState(
    val baseUrl: String = "",
    val devToken: String = "",
    val simulatedDroneEnabled: Boolean = false,
    val photoFormat: DjiPhotoFormat = DjiPhotoFormat.JPEG,
    val error: String? = null,
)

@HiltViewModel
class SettingsViewModel
    @Inject
    constructor(
        private val settingsStore: SecureSettingsStore,
        private val simulatorSettingsStore: SimulatorSettingsStore,
        private val photoFormatStore: PhotoFormatStore,
    ) : ViewModel() {
        private val _state =
            MutableStateFlow(
                SettingsUiState(
                    baseUrl = settingsStore.baseUrl(),
                    devToken = settingsStore.devToken(),
                    simulatedDroneEnabled = simulatorSettingsStore.isEnabled(),
                    photoFormat = photoFormatStore.format(),
                ),
            )
        val state: StateFlow<SettingsUiState> = _state.asStateFlow()

        fun onBaseUrlChange(value: String) {
            _state.update { it.copy(baseUrl = value, error = null) }
        }

        fun onDevTokenChange(value: String) {
            _state.update { it.copy(devToken = value, error = null) }
        }

        fun onSimulatedDroneChange(enabled: Boolean) {
            simulatorSettingsStore.setEnabled(enabled)
            _state.update { it.copy(simulatedDroneEnabled = enabled) }
        }

        fun onPhotoFormatChange(format: DjiPhotoFormat) {
            photoFormatStore.setFormat(format)
            _state.update { it.copy(photoFormat = format) }
        }

        fun save(): Boolean {
            val current = _state.value
            val url = current.baseUrl.trim()
            val token = current.devToken.trim()
            return when {
                !url.startsWith("http://") && !url.startsWith("https://") -> {
                    _state.update {
                        it.copy(error = "URL-ul API trebuie să înceapă cu http:// sau https://.")
                    }
                    false
                }
                token.isBlank() -> {
                    _state.update { it.copy(error = "Tokenul de dezvoltare nu poate fi gol.") }
                    false
                }
                else -> {
                    settingsStore.save(url, token)
                    _state.update { it.copy(baseUrl = url, devToken = token, error = null) }
                    true
                }
            }
        }
    }
