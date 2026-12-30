@file:Suppress("MagicNumber")

package ro.agridrone.drone.dji

import ro.agridrone.drone.api.Telemetry

data class DjiTelemetryContext(
    val timestampMs: Long = System.currentTimeMillis(),
    val connected: Boolean = true,
    val virtualStickEnabled: Boolean = false,
    val landing: Boolean = false,
    val signalLost: Boolean = false,
    val rcSignalPct: Int = 100,
    val gimbalPitchDeg: Float = 0f,
)

object DjiTelemetryMapper {
    fun map(
        flightState: DjiFlightStateSource?,
        batteryState: DjiBatteryStateSource?,
        context: DjiTelemetryContext,
    ): Telemetry {
        val latitude = finiteOrZero(flightState?.latitude)
        val longitude = finiteOrZero(flightState?.longitude)
        val altitude = finiteOrZero(flightState?.altitudeM?.toDouble())
        val homeRecorded =
            flightState?.homeLocationSet == true &&
                flightState.homeLatitude?.isFinite() == true &&
                flightState.homeLongitude?.isFinite() == true
        val homeLatitude = if (homeRecorded) flightState?.homeLatitude ?: 0.0 else 0.0
        val homeLongitude = if (homeRecorded) flightState?.homeLongitude ?: 0.0 else 0.0
        val batteryPct =
            (batteryState?.chargeRemainingInPercent ?: 0)
                .toDouble()
                .coerceIn(0.0, 100.0)
        val voltageMv = batteryState?.voltage?.coerceAtLeast(0) ?: 0
        val remainingTimeS = (flightState?.remainingFlightTimeS ?: 0).coerceAtLeast(0)
        val gpsSatellites = flightState?.satelliteCount?.coerceAtLeast(0) ?: 0
        val heading = normalizeDegrees(finiteOrZero(flightState?.aircraftHeadDirection?.toDouble()))
        val rcSignalPct = context.rcSignalPct.coerceIn(0, 100)
        return Telemetry(
            timestampMs = context.timestampMs,
            latitude = latitude,
            longitude = longitude,
            altitudeRelativeM = altitude,
            velocityNorthMs = finiteOrZero(flightState?.velocityX?.toDouble()),
            velocityEastMs = finiteOrZero(flightState?.velocityY?.toDouble()),
            velocityDownMs = finiteOrZero(flightState?.velocityZ?.toDouble()),
            headingDeg = heading,
            batteryPct = batteryPct,
            batteryVoltageMv = voltageMv,
            estimatedRemainingFlightTimeS = remainingTimeS,
            gpsSatellites = gpsSatellites,
            homeLatitude = homeLatitude,
            homeLongitude = homeLongitude,
            homeRecorded = homeRecorded,
            rcSignalPct = rcSignalPct,
            isSignalLost = context.signalLost || rcSignalPct <= 0,
            isConnected = context.connected,
            isFlying = flightState?.isFlying == true,
            isVirtualStickEnabled = context.virtualStickEnabled,
            isReturningHome = flightState?.isReturningHome == true,
            isLanding = context.landing || flightState?.isLandingMode == true,
            gimbalPitchDeg = context.gimbalPitchDeg,
        )
    }

    private fun finiteOrZero(value: Double?): Double = if (value != null && value.isFinite()) value else 0.0

    private fun normalizeDegrees(degrees: Double): Double {
        val wrapped = degrees % FULL_CIRCLE_DEG
        return if (wrapped < 0.0) wrapped + FULL_CIRCLE_DEG else wrapped
    }

    private const val FULL_CIRCLE_DEG = 360.0
}
