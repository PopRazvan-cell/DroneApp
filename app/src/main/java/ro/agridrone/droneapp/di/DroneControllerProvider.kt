package ro.agridrone.droneapp.di

import ro.agridrone.core.mission.MissionPlan
import ro.agridrone.drone.api.DroneController
import ro.agridrone.drone.dji.DjiMini2Controller
import ro.agridrone.droneapp.BuildConfig
import ro.agridrone.droneapp.settings.SimulatorSettingsStore
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

interface SimulatorControllerFactory {
    fun create(
        homeLatitude: Double,
        homeLongitude: Double,
    ): DroneController
}

data class DroneControllerSession(
    val controller: DroneController,
    val simulated: Boolean,
    val closeOnRelease: Boolean,
)

@Singleton
class DroneControllerProvider
    @Inject
    constructor(
        private val djiProvider: Provider<DjiMini2Controller>,
        private val simulatorSettingsStore: SimulatorSettingsStore,
        private val simulatorFactory: SimulatorControllerFactory,
    ) {
        fun create(mission: MissionPlan): DroneControllerSession {
            if (BuildConfig.DEBUG && simulatorSettingsStore.isEnabled()) {
                val firstPoint = mission.photoPoints.minByOrNull { it.index }
                val latitude = firstPoint?.lat ?: DEFAULT_LATITUDE
                val longitude = firstPoint?.lon ?: DEFAULT_LONGITUDE
                return DroneControllerSession(
                    controller = simulatorFactory.create(latitude, longitude),
                    simulated = true,
                    closeOnRelease = true,
                )
            }
            return DroneControllerSession(
                controller = djiProvider.get(),
                simulated = false,
                closeOnRelease = false,
            )
        }

        private companion object {
            const val DEFAULT_LATITUDE = 44.55
            const val DEFAULT_LONGITUDE = 27.10
        }
    }
