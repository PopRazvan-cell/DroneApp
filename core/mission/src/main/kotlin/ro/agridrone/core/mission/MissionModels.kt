@file:Suppress("LongParameterList")

package ro.agridrone.core.mission

data class GeoPoint(
    val lon: Double,
    val lat: Double,
)

data class PhotoPoint(
    val index: Int,
    val lon: Double,
    val lat: Double,
    val leg: Int,
)

data class MissionLeg(
    val index: Int,
    val startPoint: Int,
    val endPoint: Int,
)

data class BatterySplit(
    val battery: Int,
    val firstPoint: Int,
    val lastPoint: Int,
)

data class MissionLimits(
    val maxAltitudeM: Double,
    val maxDistanceM: Double,
    val minBatteryPctToContinue: Double,
)

data class MissionEstimates(
    val durationMin: Double,
    val photos: Int,
    val batteries: Int,
)

data class GeoPolygon(
    val rings: List<List<GeoPoint>>,
)

data class MissionPlan(
    val formatVersion: Int,
    val missionId: String,
    val parcelId: String,
    val name: String,
    val sha256: String,
    val altitudeM: Double,
    val speedMs: Double,
    val gimbalPitchDeg: Double,
    val captureMode: String,
    val photoPoints: List<PhotoPoint>,
    val legs: List<MissionLeg>,
    val batterySplits: List<BatterySplit>,
    val geofence: GeoPolygon,
    val limits: MissionLimits,
    val estimates: MissionEstimates,
)
