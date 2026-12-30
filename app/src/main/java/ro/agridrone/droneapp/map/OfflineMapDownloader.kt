package ro.agridrone.droneapp.map

import android.content.Context
import android.os.Handler
import android.os.Looper
import dagger.hilt.android.qualifiers.ApplicationContext
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineRegionError
import org.maplibre.android.offline.OfflineRegionStatus
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition
import ro.agridrone.core.mission.MissionPlan
import javax.inject.Inject
import javax.inject.Singleton

sealed interface OfflineMapDownloadState {
    data class Downloading(
        val completedResources: Long,
        val requiredResources: Long,
    ) : OfflineMapDownloadState

    data object Complete : OfflineMapDownloadState

    data class Failed(
        val message: String,
    ) : OfflineMapDownloadState
}

@Singleton
class OfflineMapDownloader
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        private val mainHandler = Handler(Looper.getMainLooper())

        fun download(
            mission: MissionPlan,
            onState: (OfflineMapDownloadState) -> Unit,
        ) {
            mainHandler.post {
                startDownload(mission, onState)
            }
        }

        private fun startDownload(
            mission: MissionPlan,
            onState: (OfflineMapDownloadState) -> Unit,
        ) {
            val bounds =
                runCatching { boundsFor(mission) }.getOrElse { error ->
                    onState(OfflineMapDownloadState.Failed("Nu pot calcula zona hărții: ${error.message}"))
                    return
                }
            val pixelRatio = context.resources.displayMetrics.density.coerceIn(MIN_PIXEL_RATIO, MAX_PIXEL_RATIO)
            val definition =
                OfflineTilePyramidRegionDefinition(
                    OfflineMapConfig.STYLE_URL,
                    bounds,
                    OfflineMapConfig.MIN_OFFLINE_ZOOM,
                    OfflineMapConfig.MAX_OFFLINE_ZOOM,
                    pixelRatio,
                )
            var region: OfflineRegion? = null
            var started = false
            var finished = false
            val timeout =
                Runnable {
                    if (!finished) {
                        finished = true
                        val message =
                            if (started) {
                                "Descărcarea hărții offline nu a mai progresat " +
                                    "${STALL_TIMEOUT_SECONDS}s. Verifică internetul și încearcă din nou."
                            } else {
                                "Descărcarea hărții offline nu a pornit în " +
                                    "${START_TIMEOUT_SECONDS}s. Verifică internetul și încearcă din nou."
                            }
                        onState(OfflineMapDownloadState.Failed(message))
                        region?.let { offlineRegion ->
                            offlineRegion.setObserver(null)
                            offlineRegion.setDownloadState(OfflineRegion.STATE_INACTIVE)
                        }
                    }
                }
            mainHandler.postDelayed(timeout, START_TIMEOUT_MS)
            OfflineManager.getInstance(context).createOfflineRegion(
                definition,
                mission.missionId.toByteArray(Charsets.UTF_8),
                object : OfflineManager.CreateOfflineRegionCallback {
                    override fun onCreate(offlineRegion: OfflineRegion) {
                        region = offlineRegion
                        offlineRegion.setObserver(
                            object : OfflineRegion.OfflineRegionObserver {
                                override fun onStatusChanged(status: OfflineRegionStatus) {
                                    if (finished) {
                                        return
                                    }
                                    if (status.requiredResourceCount > 0L) {
                                        started = true
                                        mainHandler.removeCallbacks(timeout)
                                        mainHandler.postDelayed(timeout, STALL_TIMEOUT_MS)
                                    }
                                    if (status.isComplete && status.requiredResourceCount > 0L) {
                                        finished = true
                                        region = null
                                        mainHandler.removeCallbacks(timeout)
                                        onState(OfflineMapDownloadState.Complete)
                                        offlineRegion.setDownloadState(OfflineRegion.STATE_INACTIVE)
                                        offlineRegion.setObserver(null)
                                    } else {
                                        onState(
                                            OfflineMapDownloadState.Downloading(
                                                completedResources = status.completedResourceCount,
                                                requiredResources = status.requiredResourceCount,
                                            ),
                                        )
                                    }
                                }

                                override fun onError(error: OfflineRegionError) {
                                    if (finished) {
                                        return
                                    }
                                    finished = true
                                    region = null
                                    mainHandler.removeCallbacks(timeout)
                                    onState(OfflineMapDownloadState.Failed(error.message))
                                }

                                override fun mapboxTileCountLimitExceeded(limit: Long) {
                                    if (finished) {
                                        return
                                    }
                                    finished = true
                                    region = null
                                    mainHandler.removeCallbacks(timeout)
                                    onState(
                                        OfflineMapDownloadState.Failed(
                                            "Limita de tile-uri offline a fost atinsă ($limit).",
                                        ),
                                    )
                                }
                            },
                        )
                        offlineRegion.setDownloadState(OfflineRegion.STATE_ACTIVE)
                    }

                    override fun onError(error: String) {
                        if (finished) {
                            return
                        }
                        finished = true
                        region = null
                        mainHandler.removeCallbacks(timeout)
                        onState(OfflineMapDownloadState.Failed(error))
                    }
                },
            )
        }

        private fun boundsFor(mission: MissionPlan): LatLngBounds {
            val builder = LatLngBounds.Builder()
            mission.geofence.rings.flatten().forEach { point ->
                builder.include(LatLng(point.lat, point.lon))
            }
            mission.photoPoints.forEach { point ->
                builder.include(LatLng(point.lat, point.lon))
            }
            return builder.build()
        }

        private companion object {
            const val MIN_PIXEL_RATIO = 1f
            const val MAX_PIXEL_RATIO = 2f
            const val START_TIMEOUT_SECONDS = 20
            const val START_TIMEOUT_MS = START_TIMEOUT_SECONDS * 1000L
            const val STALL_TIMEOUT_SECONDS = 60
            const val STALL_TIMEOUT_MS = STALL_TIMEOUT_SECONDS * 1000L
        }
    }
