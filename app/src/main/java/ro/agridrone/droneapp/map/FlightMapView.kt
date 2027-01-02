@file:Suppress("ComplexCondition", "MagicNumber", "ReturnCount", "TooManyFunctions")

package ro.agridrone.droneapp.map

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import ro.agridrone.core.mission.MissionPlan
import ro.agridrone.core.mission.PhotoPoint
import kotlin.math.max

@Composable
fun FlightMapView(
    mission: MissionPlan,
    overlay: FlightMapOverlay,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val controller = remember(mission.missionId) { FlightMapController(context, mission) }

    DisposableEffect(lifecycleOwner, controller) {
        controller.load()
        val observer =
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> controller.mapView.onStart()
                    Lifecycle.Event.ON_RESUME -> controller.mapView.onResume()
                    Lifecycle.Event.ON_PAUSE -> controller.mapView.onPause()
                    Lifecycle.Event.ON_STOP -> controller.mapView.onStop()
                    Lifecycle.Event.ON_DESTROY -> controller.mapView.onDestroy()
                    else -> Unit
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    AndroidView(
        factory = { controller.mapView },
        update = { controller.update(overlay) },
        modifier = modifier,
    )
}

private class FlightMapController(
    context: android.content.Context,
    private val mission: MissionPlan,
) {
    val mapView: MapView = MapView(context).also { it.onCreate(null) }

    private var map: MapLibreMap? = null
    private var styleReady = false
    private var loaded = false
    private var pendingOverlay: FlightMapOverlay? = null
    private var remainingSource: GeoJsonSource? = null
    private var completedSource: GeoJsonSource? = null
    private var missedSource: GeoJsonSource? = null
    private var droneSource: GeoJsonSource? = null
    private var homeSource: GeoJsonSource? = null

    fun load() {
        if (loaded) {
            return
        }
        loaded = true
        mapView.getMapAsync { mapLibreMap ->
            map = mapLibreMap
            mapLibreMap.setStyle(Style.Builder().fromUri(OfflineMapConfig.STYLE_URL)) { style ->
                addLayers(style)
                styleReady = true
                mapLibreMap.moveCamera(
                    CameraUpdateFactory.newCameraPosition(
                        CameraPosition.Builder().target(centerOf(mission)).zoom(previewZoom()).build(),
                    ),
                )
                applyOverlay()
            }
        }
    }

    fun update(overlay: FlightMapOverlay) {
        pendingOverlay = overlay
        applyOverlay()
    }

    private fun addLayers(style: Style) {
        style.addSource(GeoJsonSource(GEOFENCE_SOURCE_ID, geofenceJson(mission)))
        style.addLayer(
            FillLayer(GEOFENCE_FILL_LAYER_ID, GEOFENCE_SOURCE_ID).withProperties(
                PropertyFactory.fillColor(GEOFENCE_COLOR),
                PropertyFactory.fillOpacity(GEOFENCE_FILL_OPACITY),
            ),
        )
        style.addLayer(
            LineLayer(GEOFENCE_LINE_LAYER_ID, GEOFENCE_SOURCE_ID).withProperties(
                PropertyFactory.lineColor(GEOFENCE_COLOR),
                PropertyFactory.lineWidth(GEOFENCE_LINE_WIDTH),
            ),
        )
        style.addSource(GeoJsonSource(PLANNED_SOURCE_ID, plannedRouteJson(mission)))
        style.addLayer(
            LineLayer(PLANNED_LAYER_ID, PLANNED_SOURCE_ID).withProperties(
                PropertyFactory.lineColor(PLANNED_COLOR),
                PropertyFactory.lineWidth(PLANNED_LINE_WIDTH),
                PropertyFactory.lineOpacity(PLANNED_LINE_OPACITY),
            ),
        )
        addDynamicCircleSource(style, REMAINING_SOURCE_ID, REMAINING_LAYER_ID, REMAINING_COLOR, 4.5f)
        addDynamicCircleSource(style, COMPLETED_SOURCE_ID, COMPLETED_LAYER_ID, COMPLETED_COLOR, 5.5f)
        addDynamicCircleSource(style, MISSED_SOURCE_ID, MISSED_LAYER_ID, MISSED_COLOR, 6f)
        addDynamicCircleSource(style, HOME_SOURCE_ID, HOME_LAYER_ID, HOME_COLOR, 7f)
        addDynamicCircleSource(style, DRONE_SOURCE_ID, DRONE_LAYER_ID, DRONE_COLOR, 8f)
        remainingSource = style.getSourceAs(REMAINING_SOURCE_ID)
        completedSource = style.getSourceAs(COMPLETED_SOURCE_ID)
        missedSource = style.getSourceAs(MISSED_SOURCE_ID)
        droneSource = style.getSourceAs(DRONE_SOURCE_ID)
        homeSource = style.getSourceAs(HOME_SOURCE_ID)
    }

    private fun addDynamicCircleSource(
        style: Style,
        sourceId: String,
        layerId: String,
        color: Int,
        radius: Float,
    ) {
        style.addSource(GeoJsonSource(sourceId, emptyCollectionJson()))
        style.addLayer(
            CircleLayer(layerId, sourceId).withProperties(
                PropertyFactory.circleColor(color),
                PropertyFactory.circleRadius(radius),
                PropertyFactory.circleStrokeColor(STROKE_COLOR),
                PropertyFactory.circleStrokeWidth(STROKE_WIDTH),
            ),
        )
    }

    private fun applyOverlay() {
        if (!styleReady) {
            return
        }
        val overlay = pendingOverlay ?: return
        val pointsByIndex = mission.photoPoints.associateBy { it.index }
        val completed = overlay.completedPointIndices.mapNotNull(pointsByIndex::get)
        val missed = overlay.missedPointIndices.mapNotNull(pointsByIndex::get)
        val excluded = overlay.completedPointIndices + overlay.missedPointIndices
        val remaining = mission.photoPoints.filterNot { it.index in excluded }
        completedSource?.setGeoJson(pointsJson(completed))
        missedSource?.setGeoJson(pointsJson(missed))
        remainingSource?.setGeoJson(pointsJson(remaining))
        val telemetry = overlay.telemetry
        droneSource?.setGeoJson(
            singlePointJson(telemetry.latitude, telemetry.longitude),
        )
        homeSource?.setGeoJson(
            if (telemetry.homeRecorded) {
                singlePointJson(telemetry.homeLatitude, telemetry.homeLongitude)
            } else {
                emptyCollectionJson()
            },
        )
    }

    private fun previewZoom(): Double {
        val outer = mission.geofence.rings.firstOrNull().orEmpty()
        if (outer.isEmpty()) {
            return 16.0
        }
        val minLat = outer.minOf { it.lat }
        val maxLat = outer.maxOf { it.lat }
        val minLon = outer.minOf { it.lon }
        val maxLon = outer.maxOf { it.lon }
        val spanM = max((maxLat - minLat) * METERS_PER_DEGREE_LAT, (maxLon - minLon) * METERS_PER_DEGREE_LAT)
        return when {
            spanM > 800.0 -> 14.5
            spanM > 400.0 -> 15.0
            spanM > 200.0 -> 15.8
            spanM > 100.0 -> 16.5
            else -> 17.0
        }
    }
}

private fun centerOf(mission: MissionPlan): LatLng {
    val points = mission.photoPoints
    if (points.isEmpty()) {
        val ring = mission.geofence.rings.firstOrNull().orEmpty()
        if (ring.isEmpty()) {
            return LatLng(DEFAULT_LAT, DEFAULT_LON)
        }
        return LatLng(ring.map { it.lat }.average(), ring.map { it.lon }.average())
    }
    return LatLng(points.map { it.lat }.average(), points.map { it.lon }.average())
}

private fun geofenceJson(mission: MissionPlan): String =
    JsonObject(
        mapOf(
            "type" to JsonPrimitive("Feature"),
            "geometry" to
                JsonObject(
                    mapOf(
                        "type" to JsonPrimitive("Polygon"),
                        "coordinates" to
                            JsonArray(
                                mission.geofence.rings.map { ring ->
                                    JsonArray(
                                        ring.map { point ->
                                            JsonArray(listOf(JsonPrimitive(point.lon), JsonPrimitive(point.lat)))
                                        },
                                    )
                                },
                            ),
                    ),
                ),
            "properties" to JsonObject(emptyMap()),
        ),
    ).toString()

private fun plannedRouteJson(mission: MissionPlan): String {
    val pointsByIndex = mission.photoPoints.associateBy { it.index }
    val features =
        buildJsonArray {
            mission.legs.forEach { leg ->
                val linePoints =
                    (leg.startPoint..leg.endPoint)
                        .mapNotNull(pointsByIndex::get)
                        .sortedBy { it.index }
                if (linePoints.size >= MIN_LINE_POINTS) {
                    add(
                        JsonObject(
                            mapOf(
                                "type" to JsonPrimitive("Feature"),
                                "geometry" to
                                    JsonObject(
                                        mapOf(
                                            "type" to JsonPrimitive("LineString"),
                                            "coordinates" to
                                                JsonArray(
                                                    linePoints.map { point ->
                                                        JsonArray(
                                                            listOf(
                                                                JsonPrimitive(point.lon),
                                                                JsonPrimitive(point.lat),
                                                            ),
                                                        )
                                                    },
                                                ),
                                        ),
                                    ),
                                "properties" to JsonObject(emptyMap()),
                            ),
                        ),
                    )
                }
            }
        }
    return buildJsonObject {
        put("type", JsonPrimitive("FeatureCollection"))
        put("features", features)
    }.toString()
}

private fun pointsJson(points: List<PhotoPoint>): String {
    val features = buildJsonArray { points.forEach { add(pointFeature(it.lon, it.lat)) } }
    return buildJsonObject {
        put("type", JsonPrimitive("FeatureCollection"))
        put("features", features)
    }.toString()
}

private fun singlePointJson(
    latitude: Double,
    longitude: Double,
): String {
    if (!latitude.isFinite() || !longitude.isFinite() || (latitude == 0.0 && longitude == 0.0)) {
        return emptyCollectionJson()
    }
    return buildJsonObject {
        put("type", JsonPrimitive("FeatureCollection"))
        put("features", buildJsonArray { add(pointFeature(longitude, latitude)) })
    }.toString()
}

private fun pointFeature(
    longitude: Double,
    latitude: Double,
): JsonObject =
    JsonObject(
        mapOf(
            "type" to JsonPrimitive("Feature"),
            "geometry" to
                JsonObject(
                    mapOf(
                        "type" to JsonPrimitive("Point"),
                        "coordinates" to JsonArray(listOf(JsonPrimitive(longitude), JsonPrimitive(latitude))),
                    ),
                ),
            "properties" to JsonObject(emptyMap()),
        ),
    )

private fun emptyCollectionJson(): String =
    buildJsonObject {
        put("type", JsonPrimitive("FeatureCollection"))
        put("features", buildJsonArray {})
    }.toString()

private const val GEOFENCE_SOURCE_ID = "flight-geofence"
private const val GEOFENCE_FILL_LAYER_ID = "flight-geofence-fill"
private const val GEOFENCE_LINE_LAYER_ID = "flight-geofence-line"
private const val PLANNED_SOURCE_ID = "flight-planned"
private const val PLANNED_LAYER_ID = "flight-planned-line"
private const val REMAINING_SOURCE_ID = "flight-remaining"
private const val REMAINING_LAYER_ID = "flight-remaining-points"
private const val COMPLETED_SOURCE_ID = "flight-completed"
private const val COMPLETED_LAYER_ID = "flight-completed-points"
private const val MISSED_SOURCE_ID = "flight-missed"
private const val MISSED_LAYER_ID = "flight-missed-points"
private const val HOME_SOURCE_ID = "flight-home"
private const val HOME_LAYER_ID = "flight-home-marker"
private const val DRONE_SOURCE_ID = "flight-drone"
private const val DRONE_LAYER_ID = "flight-drone-marker"
private const val GEOFENCE_COLOR = 0xFF1565C0.toInt()
private const val GEOFENCE_FILL_OPACITY = 0.15f
private const val GEOFENCE_LINE_WIDTH = 2f
private const val PLANNED_COLOR = 0xFFFFFFFF.toInt()
private const val PLANNED_LINE_WIDTH = 2f
private const val PLANNED_LINE_OPACITY = 0.75f
private const val REMAINING_COLOR = 0xFF90CAF9.toInt()
private const val COMPLETED_COLOR = 0xFF43A047.toInt()
private const val MISSED_COLOR = 0xFFE53935.toInt()
private const val HOME_COLOR = 0xFF00C853.toInt()
private const val DRONE_COLOR = 0xFFFFD600.toInt()
private const val STROKE_COLOR = 0xFF000000.toInt()
private const val STROKE_WIDTH = 1.5f
private const val MIN_LINE_POINTS = 2
private const val METERS_PER_DEGREE_LAT = 111_320.0
private const val DEFAULT_LAT = 44.55
private const val DEFAULT_LON = 27.10
