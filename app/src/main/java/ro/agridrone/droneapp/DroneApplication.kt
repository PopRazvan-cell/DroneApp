package ro.agridrone.droneapp

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import org.maplibre.android.MapLibre
import ro.agridrone.core.data.api.DroneApiClientFactory
import ro.agridrone.core.data.db.DroneDatabase
import ro.agridrone.core.data.sync.ApiCredentials
import ro.agridrone.core.data.sync.SyncEnvironment
import ro.agridrone.droneapp.settings.SecureSettingsStore
import javax.inject.Inject

@HiltAndroidApp
class DroneApplication : Application() {
    @Inject
    lateinit var settingsStore: SecureSettingsStore

    @Inject
    lateinit var clientFactory: DroneApiClientFactory

    override fun onCreate() {
        super.onCreate()
        CrashLogger.install(this)
        CrashLogger.recoverAbruptOperation(this)
        MapLibre.getInstance(this)
        SyncEnvironment.initialize(
            database = DroneDatabase.getInstance(this),
            credentialsProvider = {
                if (settingsStore.isConfigured()) {
                    ApiCredentials(
                        baseUrl = settingsStore.baseUrl(),
                        bearerToken = settingsStore.devToken(),
                    )
                } else {
                    null
                }
            },
            clientFactory = clientFactory,
        )
    }
}
