@file:Suppress("CyclomaticComplexMethod", "LongMethod", "MagicNumber")

package ro.agridrone.drone.dji

import ro.agridrone.drone.api.DroneEvent

data class DjiDiagnosticItem(
    val type: String,
    val code: Int,
    val subCode: Int? = null,
    val reason: String,
    val solution: String? = null,
) {
    val key: String
        get() = "$type:$code:${subCode ?: -1}:${reason.take(REASON_KEY_LENGTH)}"

    private companion object {
        const val REASON_KEY_LENGTH = 48
    }
}

data class DjiEventSnapshot(
    val goingHome: Boolean = false,
    val batteryWarning: Boolean = false,
    val signalLost: Boolean = false,
    val flying: Boolean = false,
    val activeWarnings: Set<String> = emptySet(),
    val activeDiagnostics: Set<String> = emptySet(),
)

data class DjiEventInput(
    val flightState: DjiFlightStateSource?,
    val batteryPct: Double?,
    val signalLevel: Int?,
    val diagnostics: List<DjiDiagnosticItem> = emptyList(),
    val timestampMs: Long = System.currentTimeMillis(),
)

data class DjiEventMapping(
    val snapshot: DjiEventSnapshot,
    val events: List<DroneEvent>,
)

object DjiEventMapper {
    fun map(
        previous: DjiEventSnapshot?,
        input: DjiEventInput,
    ): DjiEventMapping {
        val old = previous ?: DjiEventSnapshot()
        val events = mutableListOf<DroneEvent>()
        val state = input.flightState
        val timestamp = input.timestampMs

        val goingHome = state?.isReturningHome == true
        if (goingHome && !old.goingHome) {
            events += DroneEvent.ReturnToHomeStarted(automatic = true, timestampMs = timestamp)
        }

        val flying = state?.isFlying == true
        if (old.flying && !flying) {
            events += DroneEvent.Landed(timestamp)
        }

        val seriousBattery = state?.isLowerThanSeriousBatteryWarningThreshold == true
        val batteryWarning =
            seriousBattery ||
                state?.isLowerThanBatteryWarningThreshold == true ||
                state?.batteryThresholdGoHomeOrLand == true ||
                (input.batteryPct != null && input.batteryPct <= LOW_BATTERY_FALLBACK_PCT)
        if (batteryWarning && !old.batteryWarning) {
            val threshold =
                when {
                    seriousBattery -> SERIOUS_BATTERY_THRESHOLD_PCT
                    state?.isLowerThanBatteryWarningThreshold == true -> LOW_BATTERY_THRESHOLD_PCT
                    state?.batteryThresholdGoHomeOrLand == true -> LOW_BATTERY_THRESHOLD_PCT
                    else -> LOW_BATTERY_FALLBACK_PCT
                }
            events +=
                DroneEvent.LowBattery(
                    batteryPct = input.batteryPct ?: 0.0,
                    thresholdPct = threshold,
                    timestampMs = timestamp,
                )
        }

        val signalLost = input.signalLevel != null && input.signalLevel <= 0
        if (signalLost && !old.signalLost) {
            events += DroneEvent.SignalLost(timestamp)
        } else if (!signalLost && old.signalLost) {
            events += DroneEvent.SignalRestored(timestamp)
        }

        val activeWarnings = collectWarnings(state)
        activeWarnings
            .filter { it !in old.activeWarnings }
            .forEach { code ->
                events +=
                    DroneEvent.Error(
                        code = code,
                        message = warningMessage(code),
                        timestampMs = timestamp,
                    )
            }

        val activeDiagnostics = input.diagnostics.map { it.key }.toSet()
        input.diagnostics
            .filter { it.key !in old.activeDiagnostics }
            .forEach { diagnostic ->
                val message =
                    listOfNotNull(
                        diagnostic.reason.takeIf { it.isNotBlank() },
                        diagnostic.solution?.takeIf { it.isNotBlank() },
                    ).joinToString(" | ")
                events +=
                    DroneEvent.Error(
                        code = "dji_diagnostic_${diagnostic.code}",
                        message = message.ifBlank { "Mesaj de diagnostic DJI ${diagnostic.code}" },
                        timestampMs = timestamp,
                    )
            }

        return DjiEventMapping(
            snapshot =
                DjiEventSnapshot(
                    goingHome = goingHome,
                    batteryWarning = batteryWarning,
                    signalLost = signalLost,
                    flying = flying,
                    activeWarnings = activeWarnings,
                    activeDiagnostics = activeDiagnostics,
                ),
            events = events,
        )
    }

    private fun collectWarnings(state: DjiFlightStateSource?): Set<String> {
        if (state == null) {
            return emptySet()
        }
        val warnings = mutableSetOf<String>()
        if (state.hasMaxAltitudeWarning) {
            warnings += "dji_max_altitude_reached"
        }
        if (state.hasMaxDistanceWarning) {
            warnings += "dji_max_distance_reached"
        }
        if (state.hasWindWarning) {
            warnings += "dji_wind_warning"
        }
        if (state.isImuPreheating) {
            warnings += "dji_imu_preheating"
        }
        if (state.isLandingConfirmationNeeded) {
            warnings += "dji_landing_confirmation_needed"
        }
        return warnings
    }

    private fun warningMessage(code: String): String =
        when (code) {
            "dji_max_altitude_reached" -> "Aeronava a atins altitudinea maximă configurată."
            "dji_max_distance_reached" -> "Aeronava a atins distanța maximă față de Home."
            "dji_wind_warning" -> "Avertizare DJI: vânt puternic."
            "dji_imu_preheating" -> "IMU se preîncălzește."
            "dji_landing_confirmation_needed" -> "DJI cere confirmarea aterizării."
            else -> "Avertizare DJI: $code"
        }

    private const val SERIOUS_BATTERY_THRESHOLD_PCT = 10.0
    private const val LOW_BATTERY_THRESHOLD_PCT = 30.0
    private const val LOW_BATTERY_FALLBACK_PCT = 20.0
}
