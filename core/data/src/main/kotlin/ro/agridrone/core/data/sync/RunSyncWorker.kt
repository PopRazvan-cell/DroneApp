package ro.agridrone.core.data.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import ro.agridrone.core.data.api.ApiError
import ro.agridrone.core.data.api.NetworkError

class RunSyncWorker(
    appContext: Context,
    workerParameters: WorkerParameters,
) : CoroutineWorker(appContext, workerParameters) {
    @Suppress("TooGenericExceptionCaught")
    override suspend fun doWork(): Result {
        val engine = SyncEnvironment.createEngine(applicationContext) ?: return Result.success()
        return try {
            engine.syncAll()
            Result.success()
        } catch (_: NetworkError) {
            Result.retry()
        } catch (error: ApiError) {
            if (error.status in CLIENT_ERROR_RANGE) Result.failure() else Result.retry()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    private companion object {
        val CLIENT_ERROR_RANGE = 400..499
    }
}
