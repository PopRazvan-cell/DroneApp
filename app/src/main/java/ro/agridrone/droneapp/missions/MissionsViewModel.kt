package ro.agridrone.droneapp.missions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import ro.agridrone.core.data.api.ApiError
import ro.agridrone.core.data.api.DroneApiClientFactory
import ro.agridrone.core.data.api.NetworkError
import ro.agridrone.core.data.api.generated.model.MissionOut
import ro.agridrone.droneapp.settings.SecureSettingsStore
import javax.inject.Inject

data class MissionsUiState(
    val configured: Boolean = false,
    val loading: Boolean = false,
    val serverStatus: String? = null,
    val serverVersion: String? = null,
    val missions: List<MissionOut> = emptyList(),
    val total: Int = 0,
    val error: String? = null,
)

@HiltViewModel
class MissionsViewModel
    @Inject
    constructor(
        private val settingsStore: SecureSettingsStore,
        private val clientFactory: DroneApiClientFactory,
    ) : ViewModel() {
        private val _state = MutableStateFlow(MissionsUiState())
        val state: StateFlow<MissionsUiState> = _state.asStateFlow()

        @Suppress("TooGenericExceptionCaught")
        fun refresh() {
            val baseUrl = settingsStore.baseUrl()
            val token = settingsStore.devToken()
            if (baseUrl.isBlank() || token.isBlank()) {
                _state.value = MissionsUiState(configured = false)
                return
            }

            _state.value = MissionsUiState(configured = true, loading = true)
            viewModelScope.launch {
                try {
                    val client = clientFactory.create(baseUrl, token)
                    val health = client.health()
                    val page = client.readyMissions()
                    _state.value =
                        MissionsUiState(
                            configured = true,
                            serverStatus = health.status.value,
                            serverVersion = health.version,
                            missions = page.items,
                            total = page.total,
                        )
                } catch (error: ApiError) {
                    _state.value =
                        MissionsUiState(
                            configured = true,
                            error = formatApiError(error),
                        )
                } catch (error: NetworkError) {
                    _state.value =
                        MissionsUiState(
                            configured = true,
                            error = error.message ?: "Eroare de rețea.",
                        )
                } catch (error: IllegalArgumentException) {
                    _state.value =
                        MissionsUiState(
                            configured = true,
                            error = error.message ?: "URL-ul API este invalid.",
                        )
                } catch (error: Exception) {
                    _state.value =
                        MissionsUiState(
                            configured = true,
                            error = "Eroare neașteptată: ${error.message ?: error.javaClass.simpleName}",
                        )
                }
            }
        }

        private fun formatApiError(error: ApiError): String {
            val detail = error.detail.takeIf { it.isNotBlank() }?.let { " — $it" }.orEmpty()
            return "Eroare API ${error.status}: ${error.title}$detail"
        }
    }
