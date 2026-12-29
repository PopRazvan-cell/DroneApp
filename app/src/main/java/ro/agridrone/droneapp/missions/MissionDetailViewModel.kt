package ro.agridrone.droneapp.missions

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import ro.agridrone.core.data.repository.RunRepository
import ro.agridrone.core.mission.MissionPlan
import ro.agridrone.core.mission.MissionValidationResult
import ro.agridrone.core.mission.MissionValidator
import javax.inject.Inject

data class MissionDetailUiState(
    val loading: Boolean = true,
    val mission: MissionPlan? = null,
    val error: String? = null,
)

@HiltViewModel
class MissionDetailViewModel
    @Inject
    constructor(
        savedStateHandle: SavedStateHandle,
        runRepository: RunRepository,
    ) : ViewModel() {
        private val missionId: String = checkNotNull(savedStateHandle["missionId"])

        val state: StateFlow<MissionDetailUiState> =
            runRepository
                .observeMissions()
                .map { missions ->
                    val entity = missions.firstOrNull { it.id == missionId }
                    if (entity == null) {
                        MissionDetailUiState(
                            loading = false,
                            error = "Misiunea nu este descărcată local.",
                        )
                    } else {
                        when (val result = MissionValidator.validate(entity.json)) {
                            is MissionValidationResult.Valid ->
                                MissionDetailUiState(
                                    loading = false,
                                    mission = result.mission,
                                )
                            is MissionValidationResult.Invalid ->
                                MissionDetailUiState(
                                    loading = false,
                                    error = result.message,
                                )
                        }
                    }
                }.stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                    initialValue = MissionDetailUiState(),
                )

        private companion object {
            const val STOP_TIMEOUT_MILLIS = 5_000L
        }
    }
