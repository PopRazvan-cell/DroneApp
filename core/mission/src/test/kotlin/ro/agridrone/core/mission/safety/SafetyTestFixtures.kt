@file:Suppress("LongParameterList", "MagicNumber")

package ro.agridrone.core.mission.safety

import ro.agridrone.core.mission.BatterySplit
import ro.agridrone.core.mission.GeoPoint
import ro.agridrone.core.mission.GeoPolygon
import ro.agridrone.core.mission.MissionEstimates
import ro.agridrone.core.mission.MissionLeg
import ro.agridrone.core.mission.MissionLimits
import ro.agridrone.core.mission.MissionPlan
import ro.agridrone.core.mission.PhotoPoint
import ro.agridrone.core.mission.executor.JournalEvent
import ro.agridrone.core.mission.executor.MissionRunJournal
import ro.agridrone.drone.api.Telemetry
import ro.agridrone.drone.sim.SimulatorConfig
import kotlin.math.cos

internal const val TEST_HOME_LAT = 44.55
internal const val TEST_HOME_LON = 27.10

internal fun testMission(
    pointCount: Int = 3,
    geofenceHalfM: Double = 100.0,
    missionAltitudeM: Double = 50.0,
    maxAltitudeM: Double = 120.0,
    maxDistanceM: Double = 500.0,
    minBatteryPct: Double = 30.0,
    speedMs: Double = 6.0,
): MissionPlan {
    val points =
        (0 until pointCount).map { index ->
            val (lat, lon) = testLatLon(northM = 10.0, eastM = 10.0 * (index + 1))
            PhotoPoint(index = index, lon = lon, lat = lat, leg = 0)
        }
    val ring =
        listOf(
            testLatLon(-geofenceHalfM, -geofenceHalfM).toGeoPoint(),
            testLatLon(-geofenceHalfM, geofenceHalfM).toGeoPoint(),
            testLatLon(geofenceHalfM, geofenceHalfM).toGeoPoint(),
            testLatLon(geofenceHalfM, -geofenceHalfM).toGeoPoint(),
            testLatLon(-geofenceHalfM, -geofenceHalfM).toGeoPoint(),
        )
    return MissionPlan(
        formatVersion = 1,
        missionId = "safety-mission",
        parcelId = "safety-parcel",
        name = "Safety test",
        sha256 = "test",
        altitudeM = missionAltitudeM,
        speedMs = speedMs,
        gimbalPitchDeg = -90.0,
        captureMode = "hover",
        photoPoints = points,
        legs = listOf(MissionLeg(index = 0, startPoint = 0, endPoint = pointCount - 1)),
        batterySplits = listOf(BatterySplit(1, 0, pointCount - 1)),
        geofence = GeoPolygon(listOf(ring)),
        limits =
            MissionLimits(
                maxAltitudeM = maxAltitudeM,
                maxDistanceM = maxDistanceM,
                minBatteryPctToContinue = minBatteryPct,
            ),
        estimates =
            MissionEstimates(
                durationMin = 1.0,
                photos = pointCount,
                batteries = 1,
            ),
    )
}

internal fun passingTelemetry(): Telemetry =
    Telemetry(
        timestampMs = 1_000L,
        latitude = TEST_HOME_LAT,
        longitude = TEST_HOME_LON,
        altitudeRelativeM = 50.0,
        batteryPct = 100.0,
        batteryVoltageMv = 8_400,
        estimatedRemainingFlightTimeS = 1_800,
        gpsSatellites = 16,
        homeLatitude = TEST_HOME_LAT,
        homeLongitude = TEST_HOME_LON,
        homeRecorded = true,
        rcSignalPct = 100,
        isConnected = true,
        isFlying = false,
    )

internal fun safetySimulatorConfig(): SimulatorConfig =
    SimulatorConfig(
        homeLatitude = TEST_HOME_LAT,
        homeLongitude = TEST_HOME_LON,
        batteryDrainBasePctPerSecond = 0.0,
        batteryDrainPerMpsPctPerSecond = 0.0,
        lowBatteryThresholdPct = 0.0,
        photoLatencyMs = 0L,
        minPhotoIntervalMs = 2_000L,
    )

internal fun testLatLon(
    northM: Double,
    eastM: Double,
): Pair<Double, Double> {
    val lat = TEST_HOME_LAT + northM / 111_320.0
    val lon =
        TEST_HOME_LON +
            eastM / (111_320.0 * cos(Math.toRadians(TEST_HOME_LAT)))
    return lat to lon
}

private fun Pair<Double, Double>.toGeoPoint(): GeoPoint = GeoPoint(lat = first, lon = second)

internal class RecordingJournal : MissionRunJournal {
    val events = mutableListOf<JournalEvent>()

    override suspend fun record(event: JournalEvent) {
        events += event
    }
}
