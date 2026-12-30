@file:Suppress("LongParameterList", "MagicNumber", "TooManyFunctions")

package ro.agridrone.core.mission.safety

import ro.agridrone.core.mission.MissionPlan
import ro.agridrone.drone.api.Telemetry
import java.util.Locale
import kotlin.math.min

enum class PreflightCheckId {
    MISSION_VALID,
    MISSION_ALTITUDE,
    GPS_SATELLITES,
    HOME_RECORDED,
    BATTERY_LEVEL,
    GEOFENCE_PROXIMITY,
    PILOT_AREA_CLEAR,
    PILOT_VLOS,
    PILOT_WIND,
}

data class PreflightCheck(
    val id: PreflightCheckId,
    val passed: Boolean,
    val message: String,
)

data class PreflightReport(
    val checks: List<PreflightCheck>,
) {
    val passed: Boolean
        get() = checks.all { it.passed }

    val failed: List<PreflightCheck>
        get() = checks.filterNot { it.passed }

    val failureSummary: String
        get() = failed.joinToString(separator = " ") { it.message }
}

data class PilotConfirmations(
    val areaClear: Boolean = false,
    val vlos: Boolean = false,
    val windAcceptable: Boolean = false,
)

data class PreflightConfig(
    val minGpsSatellites: Int = 10,
    val startBatteryMinPct: Double = 90.0,
    val resumeBatteryMinPct: Double = 0.0,
    val maxGeofenceDistanceM: Double = 100.0,
    val hardMaxAltitudeM: Double = 120.0,
) {
    init {
        require(minGpsSatellites >= HARD_MIN_GPS_SATELLITES) {
            "Numărul minim de sateliți nu poate fi sub $HARD_MIN_GPS_SATELLITES."
        }
        require(startBatteryMinPct >= HARD_START_BATTERY_MIN_PCT) {
            "Pragul de baterie la start nu poate fi sub $HARD_START_BATTERY_MIN_PCT%."
        }
        require(resumeBatteryMinPct >= 0.0) { "Pragul de baterie la reluare nu poate fi negativ." }
        require(maxGeofenceDistanceM in 0.0..HARD_MAX_GEOFENCE_DISTANCE_M) {
            "Distanța maximă față de geofence nu poate depăși $HARD_MAX_GEOFENCE_DISTANCE_M m."
        }
        require(hardMaxAltitudeM in 1.0..HARD_MAX_ALTITUDE_M) {
            "Limita maximă de altitudine nu poate depăși $HARD_MAX_ALTITUDE_M m."
        }
    }

    companion object {
        const val HARD_MIN_GPS_SATELLITES = 10
        const val HARD_START_BATTERY_MIN_PCT = 90.0
        const val HARD_MAX_GEOFENCE_DISTANCE_M = 100.0
        const val HARD_MAX_ALTITUDE_M = 120.0
    }
}

object PreflightChecker {
    fun evaluate(
        mission: MissionPlan,
        telemetry: Telemetry,
        confirmations: PilotConfirmations,
        isResume: Boolean = false,
        missionValid: Boolean = true,
        config: PreflightConfig = PreflightConfig(),
    ): PreflightReport {
        val checks = mutableListOf<PreflightCheck>()
        checks += checkMissionValid(mission, missionValid)
        checks += checkMissionAltitude(mission, config)
        checks += checkGps(telemetry, config)
        checks += checkHome(telemetry)
        checks += checkBattery(mission, telemetry, isResume, config)
        checks += checkGeofenceProximity(mission, telemetry, config)
        checks += checkPilotArea(confirmations)
        checks += checkPilotVlos(confirmations)
        checks += checkPilotWind(confirmations)
        return PreflightReport(checks)
    }

    private fun checkMissionValid(
        mission: MissionPlan,
        missionValid: Boolean,
    ): PreflightCheck {
        val passed = missionValid && mission.formatVersion == 1 && mission.photoPoints.isNotEmpty()
        return PreflightCheck(
            id = PreflightCheckId.MISSION_VALID,
            passed = passed,
            message = if (passed) "Misiune validă." else "Misiunea nu este validă.",
        )
    }

    private fun checkMissionAltitude(
        mission: MissionPlan,
        config: PreflightConfig,
    ): PreflightCheck {
        val allowed = min(PreflightConfig.HARD_MAX_ALTITUDE_M, config.hardMaxAltitudeM)
        val missionLimit = mission.limits.maxAltitudeM
        val passed = missionLimit <= allowed && mission.altitudeM <= missionLimit
        val message =
            when {
                passed -> "Altitudinea misiunii este în limite."
                missionLimit > allowed ->
                    "Limita de altitudine a misiunii ($missionLimit m) depășește maximul permis ($allowed m)."
                else ->
                    "Altitudinea misiunii (${mission.altitudeM} m) depășește limita misiunii ($missionLimit m)."
            }
        return PreflightCheck(PreflightCheckId.MISSION_ALTITUDE, passed, message)
    }

    private fun checkGps(
        telemetry: Telemetry,
        config: PreflightConfig,
    ): PreflightCheck {
        val passed = telemetry.gpsSatellites >= config.minGpsSatellites
        val message =
            if (passed) {
                "GPS: ${telemetry.gpsSatellites} sateliți."
            } else {
                "GPS insuficient: ${telemetry.gpsSatellites} sateliți (minim ${config.minGpsSatellites})."
            }
        return PreflightCheck(PreflightCheckId.GPS_SATELLITES, passed, message)
    }

    private fun checkHome(telemetry: Telemetry): PreflightCheck {
        val validCoordinates =
            telemetry.homeLatitude.isFinite() &&
                telemetry.homeLongitude.isFinite() &&
                telemetry.homeLatitude in -90.0..90.0 &&
                telemetry.homeLongitude in -180.0..180.0
        val passed = telemetry.homeRecorded && validCoordinates
        return PreflightCheck(
            PreflightCheckId.HOME_RECORDED,
            passed,
            if (passed) "Punct Home înregistrat." else "Punctul Home nu este înregistrat.",
        )
    }

    private fun checkBattery(
        mission: MissionPlan,
        telemetry: Telemetry,
        isResume: Boolean,
        config: PreflightConfig,
    ): PreflightCheck {
        val requiredPct =
            if (isResume) {
                maxOf(mission.limits.minBatteryPctToContinue, config.resumeBatteryMinPct)
            } else {
                config.startBatteryMinPct
            }
        val passed = telemetry.batteryPct >= requiredPct
        val label =
            if (isResume) {
                "pragul de reluare"
            } else {
                "pragul de start"
            }
        val message =
            if (passed) {
                "Baterie: ${formatPct(telemetry.batteryPct)}%."
            } else {
                "Baterie insuficientă: ${formatPct(telemetry.batteryPct)}% " +
                    "(minim ${formatPct(requiredPct)}% $label)."
            }
        return PreflightCheck(PreflightCheckId.BATTERY_LEVEL, passed, message)
    }

    private fun checkGeofenceProximity(
        mission: MissionPlan,
        telemetry: Telemetry,
        config: PreflightConfig,
    ): PreflightCheck {
        val status =
            GeofenceMath.status(
                latitude = telemetry.latitude,
                longitude = telemetry.longitude,
                polygon = mission.geofence,
            )
        val passed = status.inside || status.distanceToBoundaryM < config.maxGeofenceDistanceM
        val message =
            if (passed) {
                "Drona este în geofence sau în apropierea lui."
            } else {
                "Drona este în afara geofence-ului la " +
                    "${formatMeters(status.distanceToBoundaryM)} m " +
                    "(maxim ${formatMeters(config.maxGeofenceDistanceM)} m)."
            }
        return PreflightCheck(PreflightCheckId.GEOFENCE_PROXIMITY, passed, message)
    }

    private fun checkPilotArea(confirmations: PilotConfirmations): PreflightCheck =
        PreflightCheck(
            PreflightCheckId.PILOT_AREA_CLEAR,
            confirmations.areaClear,
            if (confirmations.areaClear) {
                "Zona liberă de oameni confirmată."
            } else {
                "Confirmarea pilotului lipsește: zona liberă de oameni."
            },
        )

    private fun checkPilotVlos(confirmations: PilotConfirmations): PreflightCheck =
        PreflightCheck(
            PreflightCheckId.PILOT_VLOS,
            confirmations.vlos,
            if (confirmations.vlos) {
                "Vizibilitate directă (VLOS) confirmată."
            } else {
                "Confirmarea pilotului lipsește: vizibilitate directă (VLOS)."
            },
        )

    private fun checkPilotWind(confirmations: PilotConfirmations): PreflightCheck =
        PreflightCheck(
            PreflightCheckId.PILOT_WIND,
            confirmations.windAcceptable,
            if (confirmations.windAcceptable) {
                "Vânt acceptabil confirmat."
            } else {
                "Confirmarea pilotului lipsește: vânt acceptabil."
            },
        )

    private fun formatPct(value: Double): String = String.format(Locale.US, "%.0f", value)

    private fun formatMeters(value: Double): String = String.format(Locale.US, "%.0f", value)
}
