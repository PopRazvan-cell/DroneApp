@file:Suppress("LongParameterList")

package ro.agridrone.drone.sim

data class SimulatorConfig(
    val homeLatitude: Double = DEFAULT_HOME_LATITUDE,
    val homeLongitude: Double = DEFAULT_HOME_LONGITUDE,
    val initialBatteryPct: Double = 100.0,
    val lowBatteryThresholdPct: Double = 30.0,
    val maxHorizontalSpeedMs: Double = 10.0,
    val maxVerticalSpeedMs: Double = 4.0,
    val maxAccelerationMs2: Double = 12.0,
    val velocityTimeConstantS: Double = 0.5,
    val photoLatencyMs: Long = 800L,
    val minPhotoIntervalMs: Long = 2_000L,
    val batteryDrainBasePctPerSecond: Double = 0.02,
    val batteryDrainPerMpsPctPerSecond: Double = 0.004,
    val gpsSatellites: Int = 16,
    val rcSignalPct: Int = 100,
    val returnToHomeHorizontalSpeedMs: Double = 6.0,
    val returnToHomeDescentSpeedMs: Double = 2.5,
    val landingSpeedMs: Double = 1.5,
) {
    companion object {
        const val DEFAULT_HOME_LATITUDE = 44.55
        const val DEFAULT_HOME_LONGITUDE = 27.10
    }
}
