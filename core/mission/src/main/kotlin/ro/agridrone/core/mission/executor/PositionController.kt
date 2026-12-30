@file:Suppress("LongMethod", "LongParameterList", "MagicNumber")

package ro.agridrone.core.mission.executor

import ro.agridrone.drone.api.Telemetry
import ro.agridrone.drone.api.VelocityCommand
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

class PositionController(
    private val config: ExecutorConfig,
    private val homeLatitude: Double,
    private val homeLongitude: Double,
) {
    private var filteredNorthM: Double? = null
    private var filteredEastM: Double? = null
    private var integralNorthMs: Double = 0.0
    private var integralEastMs: Double = 0.0
    private var integralDownMs: Double = 0.0

    fun reset() {
        filteredNorthM = null
        filteredEastM = null
        integralNorthMs = 0.0
        integralEastMs = 0.0
        integralDownMs = 0.0
    }

    fun update(
        telemetry: Telemetry,
        targetLatitude: Double,
        targetLongitude: Double,
        targetAltitudeM: Double,
        maxHorizontalSpeedMs: Double,
        desiredHeadingDeg: Double?,
        dtMs: Long,
    ): PositionControlOutput {
        val dtSeconds = (dtMs / MILLIS_PER_SECOND).coerceIn(MIN_DT_S, MAX_DT_S)
        val measuredNorth = northMeters(telemetry.latitude)
        val measuredEast = eastMeters(telemetry.longitude)
        val previousNorth = filteredNorthM
        val previousEast = filteredEastM
        val north =
            if (previousNorth == null || previousEast == null) {
                measuredNorth
            } else {
                previousNorth + config.positionFilterAlpha * (measuredNorth - previousNorth)
            }
        val east =
            if (previousNorth == null || previousEast == null) {
                measuredEast
            } else {
                previousEast + config.positionFilterAlpha * (measuredEast - previousEast)
            }
        filteredNorthM = north
        filteredEastM = east

        val targetNorth = northMeters(targetLatitude)
        val targetEast = eastMeters(targetLongitude)
        val errorNorth = targetNorth - north
        val errorEast = targetEast - east
        val errorMagnitude = hypot(errorNorth, errorEast)

        var pNorth = config.kpHorizontal * errorNorth
        var pEast = config.kpHorizontal * errorEast
        val pMagnitude = hypot(pNorth, pEast)
        val approachLimit =
            min(
                maxHorizontalSpeedMs,
                sqrt(2.0 * config.approachBrakeMs2 * errorMagnitude),
            )
        if (pMagnitude > approachLimit && pMagnitude > 0.0) {
            val scale = approachLimit / pMagnitude
            pNorth *= scale
            pEast *= scale
        }

        if (errorMagnitude > config.integralDeadbandM) {
            integralNorthMs += config.kiHorizontal * errorNorth * dtSeconds
            integralEastMs += config.kiHorizontal * errorEast * dtSeconds
            val integralScale = scaleForLimit(integralNorthMs, integralEastMs, maxHorizontalSpeedMs)
            if (integralScale < 1.0) {
                integralNorthMs *= integralScale
                integralEastMs *= integralScale
            }
        }

        var commandNorth =
            pNorth + integralNorthMs - config.kdVelocity * telemetry.velocityNorthMs
        var commandEast =
            pEast + integralEastMs - config.kdVelocity * telemetry.velocityEastMs
        val commandScale = scaleForLimit(commandNorth, commandEast, maxHorizontalSpeedMs)
        if (commandScale < 1.0) {
            commandNorth *= commandScale
            commandEast *= commandScale
        }

        val altitudeError = targetAltitudeM - telemetry.altitudeRelativeM
        val proportionalDown = config.kpVertical * altitudeError
        if (abs(altitudeError) > config.integralDeadbandM) {
            integralDownMs += config.kiVertical * altitudeError * dtSeconds
            integralDownMs = integralDownMs.coerceIn(-config.maxVerticalSpeedMs, config.maxVerticalSpeedMs)
        }
        val rawDown = -(proportionalDown + integralDownMs)
        val commandDown = rawDown.coerceIn(-config.maxVerticalSpeedMs, config.maxVerticalSpeedMs)

        val yawRate =
            if (desiredHeadingDeg == null) {
                0.0
            } else {
                val headingError = shortestAngleDeg(desiredHeadingDeg - telemetry.headingDeg)
                (config.kpYaw * headingError).coerceIn(-config.maxYawRateDegS, config.maxYawRateDegS)
            }

        return PositionControlOutput(
            command =
                VelocityCommand(
                    northMs = commandNorth,
                    eastMs = commandEast,
                    downMs = commandDown,
                    yawRateDegS = yawRate,
                ),
            horizontalErrorM = errorMagnitude,
            verticalErrorM = altitudeError,
        )
    }

    fun northMeters(latitude: Double): Double = (latitude - homeLatitude) * METERS_PER_DEGREE_LATITUDE

    fun eastMeters(longitude: Double): Double =
        (longitude - homeLongitude) *
            METERS_PER_DEGREE_LATITUDE *
            max(cos(Math.toRadians(homeLatitude)), MIN_COSINE_LATITUDE)

    private fun scaleForLimit(
        north: Double,
        east: Double,
        limit: Double,
    ): Double {
        val magnitude = hypot(north, east)
        return if (magnitude > limit && magnitude > 0.0) limit / magnitude else 1.0
    }

    private fun shortestAngleDeg(angle: Double): Double {
        val normalized = ((angle % FULL_CIRCLE_DEG) + FULL_CIRCLE_DEG) % FULL_CIRCLE_DEG
        return if (normalized > HALF_CIRCLE_DEG) normalized - FULL_CIRCLE_DEG else normalized
    }

    companion object {
        const val METERS_PER_DEGREE_LATITUDE = 111_320.0
        private const val MIN_COSINE_LATITUDE = 1e-6
        private const val MILLIS_PER_SECOND = 1_000.0
        private const val MIN_DT_S = 0.01
        private const val MAX_DT_S = 0.25
        private const val FULL_CIRCLE_DEG = 360.0
        private const val HALF_CIRCLE_DEG = 180.0
    }
}
