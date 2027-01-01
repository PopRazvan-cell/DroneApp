package ro.agridrone.droneapp.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import ro.agridrone.core.data.api.DroneApiClientFactory
import ro.agridrone.core.data.db.DroneDatabase
import ro.agridrone.core.data.repository.RunRepository
import ro.agridrone.core.data.sync.SyncScheduler
import ro.agridrone.drone.dji.DjiMini2Controller
import ro.agridrone.droneapp.settings.PhotoFormatStore
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides
    @Singleton
    fun provideDroneApiClientFactory(): DroneApiClientFactory = DroneApiClientFactory()

    @Provides
    @Singleton
    fun provideDatabase(
        @ApplicationContext context: Context,
    ): DroneDatabase = DroneDatabase.getInstance(context)

    @Provides
    @Singleton
    fun provideRunRepository(
        database: DroneDatabase,
        @ApplicationContext context: Context,
    ): RunRepository =
        RunRepository(database) {
            SyncScheduler.enqueue(context)
        }

    @Provides
    @Singleton
    fun provideDjiMini2Controller(photoFormatStore: PhotoFormatStore): DjiMini2Controller =
        DjiMini2Controller(photoFormatProvider = { photoFormatStore.format() })
}
