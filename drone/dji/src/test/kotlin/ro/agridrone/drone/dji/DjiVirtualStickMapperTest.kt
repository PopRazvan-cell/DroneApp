@file:Suppress("MagicNumber")

package ro.agridrone.drone.dji

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ro.agridrone.drone.api.VelocityCommand

class DjiVirtualStickMapperTest {
    @Test
    fun mapsNedAxesToDjiGroundVelocityFrame() {
        val north = DjiVirtualStickMapper.toSetpoint(VelocityCommand(northMs = 3.0))
        assertEquals(3.0f, north.roll, 1e-4f)
        assertEquals(0.0f, north.pitch, 1e-4f)

        val east = DjiVirtualStickMapper.toSetpoint(VelocityCommand(eastMs = -2.0))
        assertEquals(-2.0f, east.pitch, 1e-4f)
        assertEquals(0.0f, east.roll, 1e-4f)

        val up = DjiVirtualStickMapper.toSetpoint(VelocityCommand(downMs = -1.0))
        assertEquals(1.0f, up.verticalThrottle, 1e-4f)

        val down = DjiVirtualStickMapper.toSetpoint(VelocityCommand(downMs = 1.5))
        assertEquals(-1.5f, down.verticalThrottle, 1e-4f)

        val yaw = DjiVirtualStickMapper.toSetpoint(VelocityCommand(yawRateDegS = 30.0))
        assertEquals(30.0f, yaw.yaw, 1e-4f)
    }

    @Test
    fun clampsHorizontalVectorVerticalAndYaw() {
        val sanitized =
            DjiVirtualStickMapper.sanitize(
                VelocityCommand(northMs = 20.0, eastMs = 20.0, downMs = -9.0, yawRateDegS = 500.0),
            )
        assert(sanitized != null)
        val horizontal = kotlin.math.hypot(sanitized!!.northMs, sanitized.eastMs)
        assertEquals(DjiVirtualStickMapper.MAX_HORIZONTAL_SPEED_MS, horizontal, 1e-6)
        assertEquals(-DjiVirtualStickMapper.MAX_VERTICAL_SPEED_MS, sanitized.downMs, 1e-6)
        assertEquals(DjiVirtualStickMapper.MAX_YAW_RATE_DEG_S, sanitized.yawRateDegS, 1e-6)
    }

    @Test
    fun nonFiniteCommandIsRejected() {
        assertNull(DjiVirtualStickMapper.sanitize(VelocityCommand(northMs = Double.NaN)))
        val setpoint = DjiVirtualStickMapper.toSetpoint(VelocityCommand(eastMs = Double.POSITIVE_INFINITY))
        assertEquals(DjiVirtualStickMapper.ZERO, setpoint)
    }

    @Test
    fun zeroCommandMapsToZeroSetpoint() {
        assertEquals(DjiVirtualStickMapper.ZERO, DjiVirtualStickMapper.toSetpoint(VelocityCommand.ZERO))
    }
}
