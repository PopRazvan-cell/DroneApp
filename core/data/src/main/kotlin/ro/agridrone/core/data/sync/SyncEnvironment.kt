package ro.agridrone.core.data.sync

import android.content.Context
import ro.agridrone.core.data.api.DroneApiClientFactory
import ro.agridrone.core.data.db.DroneDatabase

data class ApiCredentials(
    val baseUrl: String,
    val bearerToken: String,
)

object SyncEnvironment {
    @Volatile
    private var database: DroneDatabase? = null

    @Volatile
    private var credentialsProvider: (() -> ApiCredentials?)? = null

    @Volatile
    private var clientFactory: DroneApiClientFactory = DroneApiClientFactory()

    fun initialize(
        database: DroneDatabase,
        credentialsProvider: () -> ApiCredentials?,
        clientFactory: DroneApiClientFactory = DroneApiClientFactory(),
    ) {
        this.database = database
        this.credentialsProvider = credentialsProvider
        this.clientFactory = clientFactory
    }

    fun createEngine(context: Context): RunSyncEngine? {
        val credentials =
            credentialsProvider
                ?.invoke()
                ?.takeIf { it.baseUrl.isNotBlank() && it.bearerToken.isNotBlank() }
                ?: return null
        val db = database ?: DroneDatabase.getInstance(context)
        return RunSyncEngine(
            database = db,
            clientFactory = clientFactory,
            baseUrl = credentials.baseUrl,
            bearerToken = credentials.bearerToken,
        )
    }
}
