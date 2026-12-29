package ro.agridrone.droneapp.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import ro.agridrone.core.data.api.DroneApiClientFactory
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides
    @Singleton
    fun provideDroneApiClientFactory(): DroneApiClientFactory = DroneApiClientFactory()
}
