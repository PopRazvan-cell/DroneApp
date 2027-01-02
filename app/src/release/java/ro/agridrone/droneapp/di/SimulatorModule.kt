package ro.agridrone.droneapp.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import ro.agridrone.drone.api.DroneController
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object SimulatorModule {
    @Provides
    @Singleton
    fun provideSimulatorControllerFactory(): SimulatorControllerFactory =
        object : SimulatorControllerFactory {
            override fun create(
                homeLatitude: Double,
                homeLongitude: Double,
            ): DroneController = error("Simulatorul nu este disponibil în build-ul release.")
        }
}
