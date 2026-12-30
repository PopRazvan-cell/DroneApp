@file:Suppress("LongParameterList")

package ro.agridrone.drone.sim

/**
 * Defecte programate relativ la momentul creării simulatorului (ms).
 * Toate pot fi combinate; cele aleatoare folosesc `seed` pentru reproductibilitate.
 */
data class SimulatorFaults(
    val constantWindNorthMs: Double = 0.0,
    val constantWindEastMs: Double = 0.0,
    val gustAmplitudeMs: Double = 0.0,
    val gustPeriodMs: Long = 5_000L,
    val gpsNoiseMeters: Double = 0.0,
    val signalLossAtMs: Long? = null,
    val signalLossDurationMs: Long? = null,
    val batteryDropAtMs: Long? = null,
    val batteryDropToPct: Double? = null,
    val pilotOverrideAtMs: Long? = null,
    val photoRefusals: Int = 0,
    val seed: Long = 0L,
)
