package ro.agridrone.drone.api

/**
 * Command in the NED frame: north/east/down in m/s and yaw rate in deg/s.
 * Negative down means climbing.
 */
data class VelocityCommand(
    val northMs: Double = 0.0,
    val eastMs: Double = 0.0,
    val downMs: Double = 0.0,
    val yawRateDegS: Double = 0.0,
) {
    companion object {
        val ZERO = VelocityCommand()
    }
}
