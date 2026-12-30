@file:Suppress("LongParameterList")

package ro.agridrone.drone.api

data class Telemetry(
    val timestampMs: Long = 0L,
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val altitudeRelativeM: Double = 0.0,
    val velocityNorthMs: Double = 0.0,
    val velocityEastMs: Double = 0.0,
    val velocityDownMs: Double = 0.0,
    val headingDeg: Double = 0.0,
    val batteryPct: Double = 100.0,
    val batteryVoltageMv: Int = 0,
    val estimatedRemainingFlightTimeS: Int = 0,
    val gpsSatellites: Int = 0,
    val homeLatitude: Double = 0.0,
    val homeLongitude: Double = 0.0,
    val homeRecorded: Boolean = false,
    val rcSignalPct: Int = 0,
    val isSignalLost: Boolean = false,
    val isConnected: Boolean = false,
    val isFlying: Boolean = false,
    val isVirtualStickEnabled: Boolean = false,
    val isReturningHome: Boolean = false,
    val isLanding: Boolean = false,
    val gimbalPitchDeg: Float = 0f,
)
