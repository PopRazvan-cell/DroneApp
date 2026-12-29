@file:Suppress("CyclomaticComplexMethod", "LongMethod", "NestedBlockDepth", "ReturnCount", "TooManyFunctions")

package ro.agridrone.core.mission

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class MissionValidationError {
    UNSUPPORTED_FORMAT_VERSION,
    HASH_MISMATCH,
    GEOFENCE_VIOLATION,
    INVALID_FORMAT,
}

sealed interface MissionValidationResult {
    data class Valid(
        val mission: MissionPlan,
    ) : MissionValidationResult

    data class Invalid(
        val error: MissionValidationError,
        val message: String,
    ) : MissionValidationResult
}

object MissionValidator {
    const val SUPPORTED_FORMAT_VERSION = 1

    fun validate(json: String): MissionValidationResult {
        val root =
            runCatching { Json.parseToJsonElement(json) as? JsonObject }.getOrNull()
                ?: return invalid(MissionValidationError.INVALID_FORMAT, "Misiunea primită nu este un JSON valid.")
        val formatVersion =
            (root["format_version"] as? JsonPrimitive)?.let { runCatching { it.int }.getOrNull() }
                ?: return invalid(MissionValidationError.INVALID_FORMAT, "Misiunea nu conține format_version.")
        if (formatVersion != SUPPORTED_FORMAT_VERSION) {
            return invalid(
                MissionValidationError.UNSUPPORTED_FORMAT_VERSION,
                "Versiune de format misiune necunoscută ($formatVersion). Actualizează aplicația.",
            )
        }

        val storedHash =
            (root["sha256"] as? JsonPrimitive)
                ?.takeIf { it.isString }
                ?.content
                ?: return invalid(MissionValidationError.INVALID_FORMAT, "Misiunea nu conține sha256.")
        val expectedHash = MissionHash.sha256OfUnsigned(root)
        if (!storedHash.equals(expectedHash, ignoreCase = true)) {
            return invalid(
                MissionValidationError.HASH_MISMATCH,
                "Misiunea nu a putut fi verificată: hash-ul nu corespunde conținutului.",
            )
        }

        val mission =
            runCatching { parseMission(root) }.getOrElse { error ->
                return invalid(
                    MissionValidationError.INVALID_FORMAT,
                    "Misiunea primită nu are formatul așteptat: ${error.message ?: "câmp lipsă"}.",
                )
            }

        mission.photoPoints.forEach { point ->
            if (!mission.geofence.covers(GeoPoint(point.lon, point.lat))) {
                return invalid(
                    MissionValidationError.GEOFENCE_VIOLATION,
                    "Misiunea este invalidă: punctul foto ${point.index} este în afara geofence-ului.",
                )
            }
        }

        return MissionValidationResult.Valid(mission)
    }

    private fun invalid(
        error: MissionValidationError,
        message: String,
    ): MissionValidationResult.Invalid = MissionValidationResult.Invalid(error, message)

    private fun parseMission(root: JsonObject): MissionPlan {
        val geofence = parseGeofence(root.getValue("geofence"))
        return MissionPlan(
            formatVersion = root.requireInt("format_version"),
            missionId = root.requireString("mission_id"),
            parcelId = root.requireString("parcel_id"),
            name = root.requireString("name"),
            sha256 = root.requireString("sha256"),
            altitudeM = root.requireDouble("altitude_m"),
            speedMs = root.requireDouble("speed_ms"),
            gimbalPitchDeg = root.requireDouble("gimbal_pitch_deg"),
            captureMode = root.requireString("capture_mode"),
            photoPoints = parsePhotoPoints(root.getValue("photo_points")),
            legs = parseLegs(root.getValue("legs")),
            batterySplits = parseBatterySplits(root.getValue("battery_splits")),
            geofence = geofence,
            limits = parseLimits(root.getValue("limits")),
            estimates = parseEstimates(root.getValue("estimates")),
        )
    }

    private fun parsePhotoPoints(element: JsonElement): List<PhotoPoint> =
        element.jsonArray.map { item ->
            val obj = item.jsonObject
            PhotoPoint(
                index = obj.requireInt("index"),
                lon = obj.requireDouble("lon"),
                lat = obj.requireDouble("lat"),
                leg = obj.requireInt("leg"),
            )
        }

    private fun parseLegs(element: JsonElement): List<MissionLeg> =
        element.jsonArray.map { item ->
            val obj = item.jsonObject
            MissionLeg(
                index = obj.requireInt("index"),
                startPoint = obj.requireInt("start_point"),
                endPoint = obj.requireInt("end_point"),
            )
        }

    private fun parseBatterySplits(element: JsonElement): List<BatterySplit> =
        element.jsonArray.map { item ->
            val obj = item.jsonObject
            BatterySplit(
                battery = obj.requireInt("battery"),
                firstPoint = obj.requireInt("first_point"),
                lastPoint = obj.requireInt("last_point"),
            )
        }

    private fun parseLimits(element: JsonElement): MissionLimits {
        val obj = element.jsonObject
        return MissionLimits(
            maxAltitudeM = obj.requireDouble("max_altitude_m"),
            maxDistanceM = obj.requireDouble("max_distance_m"),
            minBatteryPctToContinue = obj.requireDouble("min_battery_pct_to_continue"),
        )
    }

    private fun parseEstimates(element: JsonElement): MissionEstimates {
        val obj = element.jsonObject
        return MissionEstimates(
            durationMin = obj.requireDouble("duration_min"),
            photos = obj.requireInt("photos"),
            batteries = obj.requireInt("batteries"),
        )
    }

    private fun parseGeofence(element: JsonElement): GeoPolygon {
        val obj = element.jsonObject
        require(obj.requireString("type") == "Polygon") { "geofence.type trebuie să fie Polygon" }
        val rings =
            obj.getValue("coordinates").jsonArray.map { ringElement ->
                ringElement.jsonArray.map { position ->
                    val coords = position.jsonArray
                    require(coords.size >= MIN_COORDINATE_COUNT) { "geofence conține o coordonată incompletă" }
                    GeoPoint(
                        lon = coords[0].jsonPrimitive.double,
                        lat = coords[1].jsonPrimitive.double,
                    )
                }
            }
        require(rings.isNotEmpty() && rings.first().size >= MIN_POLYGON_POINTS) {
            "geofence-ul nu are un inel exterior valid"
        }
        return GeoPolygon(rings)
    }

    private fun GeoPolygon.covers(point: GeoPoint): Boolean {
        val outer = rings.firstOrNull() ?: return false
        if (!pointInRing(outer, point, includeBoundary = true)) {
            return false
        }
        for (index in 1 until rings.size) {
            if (pointInRing(rings[index], point, includeBoundary = false)) {
                return false
            }
        }
        return true
    }

    private fun pointInRing(
        ring: List<GeoPoint>,
        point: GeoPoint,
        includeBoundary: Boolean,
    ): Boolean {
        var inside = false
        var previous = ring.last()
        for (current in ring) {
            if (onSegment(previous, current, point)) {
                return includeBoundary
            }
            val crossesLatitude = (current.lat > point.lat) != (previous.lat > point.lat)
            if (crossesLatitude) {
                val intersectionLon =
                    (previous.lon - current.lon) * (point.lat - current.lat) /
                        (previous.lat - current.lat) + current.lon
                if (point.lon < intersectionLon) {
                    inside = !inside
                }
            }
            previous = current
        }
        return inside
    }

    private fun onSegment(
        start: GeoPoint,
        end: GeoPoint,
        point: GeoPoint,
    ): Boolean {
        val cross = (point.lon - start.lon) * (end.lat - start.lat) - (point.lat - start.lat) * (end.lon - start.lon)
        if (abs(cross) > EPSILON) {
            return false
        }
        return point.lon >= min(start.lon, end.lon) - EPSILON &&
            point.lon <= max(start.lon, end.lon) + EPSILON &&
            point.lat >= min(start.lat, end.lat) - EPSILON &&
            point.lat <= max(start.lat, end.lat) + EPSILON
    }

    private fun JsonObject.requireString(name: String): String {
        val value = getValue(name)
        require(value is JsonPrimitive && value.isString) { "$name trebuie să fie string" }
        return value.content
    }

    private fun JsonObject.requireDouble(name: String): Double = getValue(name).jsonPrimitive.double

    private fun JsonObject.requireInt(name: String): Int = getValue(name).jsonPrimitive.int

    private const val EPSILON = 1e-12
    private const val MIN_COORDINATE_COUNT = 2
    private const val MIN_POLYGON_POINTS = 3
}
