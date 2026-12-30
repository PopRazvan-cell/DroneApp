package ro.agridrone.droneapp.missions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ro.agridrone.core.data.api.ApiError
import ro.agridrone.core.data.api.DroneApiClientFactory
import ro.agridrone.core.data.api.NetworkError
import ro.agridrone.core.data.api.generated.model.MissionOut
import ro.agridrone.core.data.db.MissionEntity
import ro.agridrone.core.data.repository.RunRepository
import ro.agridrone.core.mission.MissionPlan
import ro.agridrone.core.mission.MissionValidationResult
import ro.agridrone.core.mission.MissionValidator
import ro.agridrone.droneapp.map.OfflineMapDownloadState
import ro.agridrone.droneapp.map.OfflineMapDownloader
import ro.agridrone.droneapp.settings.SecureSettingsStore
import javax.inject.Inject

data class MissionListItem(
    val id: String,
    val name: String,
    val parcelId: String,
    val durationMin: Double?,
    val photos: Int?,
    val batteries: Int?,
    val downloaded: Boolean,
    val offlineStatus: String? = null,
    val offlineMapDownloading: Boolean = false,
    val offlineMapReady: Boolean = false,
)

data class MissionsUiState(
    val configured: Boolean = false,
    val loading: Boolean = false,
    val serverStatus: String? = null,
    val serverVersion: String? = null,
    val missions: List<MissionListItem> = emptyList(),
    val error: String? = null,
    val downloadingMissionId: String? = null,
    val downloadError: String? = null,
)

@HiltViewModel
class MissionsViewModel
    @Inject
    constructor(
        private val settingsStore: SecureSettingsStore,
        private val clientFactory: DroneApiClientFactory,
        private val runRepository: RunRepository,
        private val offlineMapDownloader: OfflineMapDownloader,
    ) : ViewModel() {
        private val _state = MutableStateFlow(MissionsUiState())
        val state: StateFlow<MissionsUiState> = _state.asStateFlow()

        private var serverMissions: List<MissionOut> = emptyList()
        private var localMissions: List<MissionEntity> = emptyList()
        private val offlineStates = mutableMapOf<String, OfflineMapDownloadState>()

        init {
            viewModelScope.launch {
                runRepository.observeMissions().collect { missions ->
                    localMissions = missions
                    publish()
                }
            }
        }

        fun refresh() {
            if (!settingsStore.isConfigured()) {
                _state.value = MissionsUiState(configured = false)
                return
            }
            _state.update { it.copy(configured = true, loading = true, error = null, downloadError = null) }
            viewModelScope.launch {
                try {
                    val client = clientFactory.create(settingsStore.baseUrl(), settingsStore.devToken())
                    val health = client.health()
                    val page = client.readyMissions()
                    serverMissions = page.items
                    _state.update {
                        it.copy(
                            configured = true,
                            loading = false,
                            serverStatus = health.status.value,
                            serverVersion = health.version,
                            error = null,
                        )
                    }
                    publish()
                } catch (error: ApiError) {
                    _state.update {
                        it.copy(
                            configured = true,
                            loading = false,
                            error = formatApiError(error),
                        )
                    }
                } catch (error: NetworkError) {
                    _state.update {
                        it.copy(
                            configured = true,
                            loading = false,
                            error = error.message ?: "Eroare de rețea.",
                        )
                    }
                } catch (error: IllegalArgumentException) {
                    _state.update {
                        it.copy(
                            configured = true,
                            loading = false,
                            error = error.message ?: "URL-ul API este invalid.",
                        )
                    }
                }
            }
        }

        @Suppress("TooGenericExceptionCaught")
        fun download(missionId: String) {
            if (!settingsStore.isConfigured() || _state.value.downloadingMissionId != null) {
                return
            }
            _state.update { it.copy(downloadingMissionId = missionId, downloadError = null) }
            viewModelScope.launch {
                try {
                    val client = clientFactory.create(settingsStore.baseUrl(), settingsStore.devToken())
                    val json = client.downloadMissionJson(missionId)
                    when (val validation = MissionValidator.validate(json)) {
                        is MissionValidationResult.Invalid -> {
                            _state.update {
                                it.copy(
                                    downloadingMissionId = null,
                                    downloadError = validation.message,
                                )
                            }
                        }
                        is MissionValidationResult.Valid -> {
                            storeAndDownloadMap(validation.mission, json)
                            _state.update { it.copy(downloadingMissionId = null) }
                        }
                    }
                } catch (error: ApiError) {
                    _state.update {
                        it.copy(
                            downloadingMissionId = null,
                            downloadError = formatApiError(error),
                        )
                    }
                } catch (error: NetworkError) {
                    _state.update {
                        it.copy(
                            downloadingMissionId = null,
                            downloadError = error.message ?: "Eroare de rețea.",
                        )
                    }
                } catch (error: Exception) {
                    _state.update {
                        it.copy(
                            downloadingMissionId = null,
                            downloadError = "Descărcarea a eșuat: ${error.message ?: error.javaClass.simpleName}",
                        )
                    }
                }
            }
        }

        private suspend fun storeAndDownloadMap(
            plan: MissionPlan,
            rawJson: String,
        ) {
            runRepository.saveMission(
                MissionEntity(
                    id = plan.missionId,
                    name = plan.name,
                    json = rawJson,
                    sha256 = plan.sha256,
                    downloadedAt = System.currentTimeMillis(),
                ),
            )
            offlineStates[plan.missionId] = OfflineMapDownloadState.Downloading(0L, 0L)
            publish()
            offlineMapDownloader.download(plan) { status ->
                offlineStates[plan.missionId] = status
                publish()
            }
        }

        @Suppress("TooGenericExceptionCaught")
        fun downloadOfflineMap(missionId: String) {
            if (offlineStates[missionId] is OfflineMapDownloadState.Downloading) {
                return
            }
            val entity = localMissions.firstOrNull { it.id == missionId } ?: return
            when (val validation = MissionValidator.validate(entity.json)) {
                is MissionValidationResult.Invalid -> {
                    _state.update { it.copy(downloadError = validation.message) }
                }
                is MissionValidationResult.Valid -> {
                    offlineStates[missionId] = OfflineMapDownloadState.Downloading(0L, 0L)
                    publish()
                    offlineMapDownloader.download(validation.mission) { status ->
                        offlineStates[missionId] = status
                        publish()
                    }
                }
            }
        }

        private fun publish() {
            val configured = settingsStore.isConfigured()
            if (!configured) {
                _state.value = MissionsUiState(configured = false)
                return
            }
            val localById = localMissions.associateBy { it.id }
            val serverIds = serverMissions.map { it.id }.toSet()
            val serverItems =
                serverMissions.map { mission ->
                    MissionListItem(
                        id = mission.id,
                        name = mission.name,
                        parcelId = mission.parcelId,
                        durationMin = mission.estimates.durationMin,
                        photos = mission.estimates.photos,
                        batteries = mission.estimates.batteries,
                        downloaded = mission.id in localById,
                        offlineStatus = offlineStatus(mission.id),
                        offlineMapDownloading = offlineStates[mission.id] is OfflineMapDownloadState.Downloading,
                        offlineMapReady = offlineStates[mission.id] == OfflineMapDownloadState.Complete,
                    )
                }
            val localOnlyItems =
                localMissions
                    .filter { it.id !in serverIds }
                    .map { entity ->
                        val plan =
                            (
                                MissionValidator.validate(entity.json) as? MissionValidationResult.Valid
                            )?.mission
                        MissionListItem(
                            id = entity.id,
                            name = entity.name,
                            parcelId = plan?.parcelId.orEmpty(),
                            durationMin = plan?.estimates?.durationMin,
                            photos = plan?.estimates?.photos,
                            batteries = plan?.estimates?.batteries,
                            downloaded = true,
                            offlineStatus = offlineStatus(entity.id),
                            offlineMapDownloading = offlineStates[entity.id] is OfflineMapDownloadState.Downloading,
                            offlineMapReady = offlineStates[entity.id] == OfflineMapDownloadState.Complete,
                        )
                    }
            _state.update { current ->
                current.copy(
                    configured = true,
                    missions = serverItems + localOnlyItems,
                )
            }
        }

        private fun offlineStatus(missionId: String): String? =
            when (val state = offlineStates[missionId]) {
                is OfflineMapDownloadState.Downloading ->
                    if (state.requiredResources > 0L) {
                        "Se descarcă harta offline (${state.completedResources}/${state.requiredResources})..."
                    } else {
                        "Se pregătește harta offline..."
                    }
                OfflineMapDownloadState.Complete -> "Hartă offline disponibilă"
                is OfflineMapDownloadState.Failed -> "Harta offline nu s-a descărcat: ${state.message}"
                null -> null
            }

        private fun formatApiError(error: ApiError): String {
            val detail = error.detail.takeIf { it.isNotBlank() }?.let { " — $it" }.orEmpty()
            return "Eroare API ${error.status}: ${error.title}$detail"
        }
    }
