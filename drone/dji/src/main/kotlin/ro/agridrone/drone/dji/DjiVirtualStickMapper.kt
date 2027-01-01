@file:Suppress("MagicNumber", "ComplexCondition")

package ro.agridrone.drone.dji

import ro.agridrone.drone.api.VelocityCommand
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Valori gata de trimis către DJI FlightControlData.
 *
 * În modul GROUND + VELOCITY al MSDK v4:
 * - pitch pozitiv = est, pitch negativ = vest;
 * - roll pozitiv = nord, roll negativ = sud;
 * - yaw pozitiv = rotire în sensul acelor de ceasornic (grade/s);
 * - verticalThrottle pozitiv = urcare (deci este -downMs).
 */
data class DjiVirtualStickSetpoint(
    val pitch: Float,
    val roll: Float,
    val yaw: Float,
    val verticalThrottle: Float,
)

object DjiVirtualStickMapper {
    const val MAX_HORIZONTAL_SPEED_MS = 15.0
    const val MAX_VERTICAL_SPEED_MS = 4.0
    const val MAX_YAW_RATE_DEG_S = 100.0

    fun sanitize(cmd: VelocityCommand): VelocityCommand? {
        if (!cmd.northMs.isFinite() ||
            !cmd.eastMs.isFinite() ||
            !cmd.downMs.isFinite() ||
            !cmd.yawRateDegS.isFinite()
        ) {
            return null
        }
        val horizontal = hypot(cmd.northMs, cmd.eastMs)
        val scale =
            if (horizontal > MAX_HORIZONTAL_SPEED_MS && horizontal > 0.0) {
                MAX_HORIZONTAL_SPEED_MS / horizontal
            } else {
                1.0
            }
        return VelocityCommand(
            northMs = cmd.northMs * scale,
            eastMs = cmd.eastMs * scale,
            downMs = cmd.downMs.coerceIn(-MAX_VERTICAL_SPEED_MS, MAX_VERTICAL_SPEED_MS),
            yawRateDegS = cmd.yawRateDegS.coerceIn(-MAX_YAW_RATE_DEG_S, MAX_YAW_RATE_DEG_S),
        )
    }

    fun toSetpoint(cmd: VelocityCommand): DjiVirtualStickSetpoint {
        val safe = sanitize(cmd) ?: VelocityCommand.ZERO
        return DjiVirtualStickSetpoint(
            pitch = cleanZero(safe.eastMs.toFloat()),
            roll = cleanZero(safe.northMs.toFloat()),
            yaw = cleanZero(safe.yawRateDegS.toFloat()),
            verticalThrottle = cleanZero((-safe.downMs).toFloat()),
        )
    }

    private fun cleanZero(value: Float): Float = if (value == 0f) 0f else value

    fun maxComponent(setpoint: DjiVirtualStickSetpoint): Float =
        maxOf(
            abs(setpoint.pitch),
            abs(setpoint.roll),
            abs(setpoint.yaw),
            abs(setpoint.verticalThrottle),
        )

    val ZERO = DjiVirtualStickSetpoint(0f, 0f, 0f, 0f)
}
