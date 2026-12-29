@file:Suppress("MagicNumber")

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
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import ro.agridrone.core.mission.BatterySplit
import ro.agridrone.core.mission.MissionPlan
import ro.agridrone.core.mission.PhotoPoint

@Composable
fun MissionMapView(
    mission: MissionPlan,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val mapView =
        remember(mission.missionId) {
            MapView(context).apply { onCreate(null) }
        }

    DisposableEffect(lifecycleOwner, mapView) {
        val observer =
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> mapView.onStart()
                    Lifecycle.Event.ON_RESUME -> mapView.onResume()
                    Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                    Lifecycle.Event.ON_STOP -> mapView.onStop()
                    Lifecycle.Event.ON_DESTROY -> mapView.onDestroy()
                    else -> Unit
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    AndroidView(
        factory = {
            mapView.apply {
                getMapAsync { map ->
                    map.setStyle(Style.Builder().fromUri(OfflineMapConfig.STYLE_URL)) { style ->
                        addMissionLayers(style, mission)
                        map.cameraPosition =
                            CameraPosition
                                .Builder()
                                .target(centerOf(mission))
                                .zoom(OfflineMapConfig.PREVIEW_ZOOM)
                                .build()
                    }
                }
            }
        },
        modifier = modifier,
    )
}

private fun addMissionLayers(
    style: Style,
    mission: MissionPlan,
) {
    style.addSource(GeoJsonSource(GEOFENCE_SOURCE_ID, polygonFeature(mission)))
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

    mission.batterySplits.forEach { split ->
        val sourceId = "battery-${split.battery}"
        val color = batteryColor(split)
        style.addSource(GeoJsonSource(sourceId, batteryFeatures(mission, split)))
        style.addLayer(
            LineLayer("$sourceId-lines", sourceId).withProperties(
                PropertyFactory.lineColor(color),
                PropertyFactory.lineWidth(BATTERY_LINE_WIDTH),
            ),
        )
        style.addLayer(
            CircleLayer("$sourceId-points", sourceId).withProperties(
                PropertyFactory.circleColor(color),
                PropertyFactory.circleRadius(POINT_RADIUS),
                PropertyFactory.circleStrokeColor(POINT_STROKE_COLOR),
                PropertyFactory.circleStrokeWidth(POINT_STROKE_WIDTH),
            ),
        )
    }
}

private fun polygonFeature(mission: MissionPlan): String =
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
                                            JsonArray(
                                                listOf(
                                                    JsonPrimitive(point.lon),
                                                    JsonPrimitive(point.lat),
                                                ),
                                            )
                                        },
                                    )
                                },
                            ),
                    ),
                ),
            "properties" to JsonObject(emptyMap()),
        ),
    ).toString()

private fun batteryFeatures(
    mission: MissionPlan,
    split: BatterySplit,
): String {
    val pointsByIndex = mission.photoPoints.associateBy { it.index }
    val splitPoints = mission.photoPoints.filter { it.index in split.firstPoint..split.lastPoint }
    val features =
        buildJsonArray {
            splitPoints.forEach { point -> add(pointFeature(point)) }
            mission.legs.forEach { leg ->
                val linePoints =
                    (leg.startPoint..leg.endPoint)
                        .mapNotNull { pointsByIndex[it] }
                        .filter { it.index in split.firstPoint..split.lastPoint }
                        .sortedBy { it.index }
                if (linePoints.size >= MIN_LINE_POINTS) {
                    add(lineFeature(linePoints))
                }
            }
        }
    return buildJsonObject {
        put("type", JsonPrimitive("FeatureCollection"))
        put("features", features)
    }.toString()
}

private fun pointFeature(point: PhotoPoint): JsonObject =
    JsonObject(
        mapOf(
            "type" to JsonPrimitive("Feature"),
            "geometry" to
                JsonObject(
                    mapOf(
                        "type" to JsonPrimitive("Point"),
                        "coordinates" to
                            JsonArray(
                                listOf(
                                    JsonPrimitive(point.lon),
                                    JsonPrimitive(point.lat),
                                ),
                            ),
                    ),
                ),
            "properties" to JsonObject(emptyMap()),
        ),
    )

private fun lineFeature(points: List<PhotoPoint>): JsonObject =
    JsonObject(
        mapOf(
            "type" to JsonPrimitive("Feature"),
            "geometry" to
                JsonObject(
                    mapOf(
                        "type" to JsonPrimitive("LineString"),
                        "coordinates" to
                            JsonArray(
                                points.map { point ->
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
    )

private fun centerOf(mission: MissionPlan): LatLng {
    val outer = mission.geofence.rings.firstOrNull().orEmpty()
    val lat = outer.map { it.lat }.average()
    val lon = outer.map { it.lon }.average()
    return LatLng(lat, lon)
}

private fun batteryColor(split: BatterySplit): Int = BATTERY_COLORS[(split.battery - 1).mod(BATTERY_COLORS.size)]

private const val GEOFENCE_SOURCE_ID = "mission-geofence"
private const val GEOFENCE_FILL_LAYER_ID = "mission-geofence-fill"
private const val GEOFENCE_LINE_LAYER_ID = "mission-geofence-line"
private const val GEOFENCE_COLOR = 0xFF1565C0.toInt()
private const val GEOFENCE_FILL_OPACITY = 0.15f
private const val GEOFENCE_LINE_WIDTH = 2f
private const val BATTERY_LINE_WIDTH = 3f
private const val POINT_RADIUS = 4.5f
private const val POINT_STROKE_COLOR = 0xFFFFFFFF.toInt()
private const val POINT_STROKE_WIDTH = 1.5f
private const val MIN_LINE_POINTS = 2
private val BATTERY_COLORS =
    listOf(
        0xFFE53935.toInt(),
        0xFF1E88E5.toInt(),
        0xFF43A047.toInt(),
        0xFFFB8C00.toInt(),
        0xFF8E24AA.toInt(),
        0xFF00ACC1.toInt(),
    )
