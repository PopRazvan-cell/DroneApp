package ro.agridrone.droneapp.settings

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject

data class SettingsUiState(
    val baseUrl: String = "",
    val devToken: String = "",
    val error: String? = null,
)

@HiltViewModel
class SettingsViewModel
    @Inject
    constructor(
        private val settingsStore: SecureSettingsStore,
    ) : ViewModel() {
        private val _state =
            MutableStateFlow(
                SettingsUiState(
                    baseUrl = settingsStore.baseUrl(),
                    devToken = settingsStore.devToken(),
                ),
            )
        val state: StateFlow<SettingsUiState> = _state.asStateFlow()

        fun onBaseUrlChange(value: String) {
            _state.update { it.copy(baseUrl = value, error = null) }
        }

        fun onDevTokenChange(value: String) {
            _state.update { it.copy(devToken = value, error = null) }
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
