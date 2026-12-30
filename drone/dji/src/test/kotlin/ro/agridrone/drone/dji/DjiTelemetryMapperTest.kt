@file:Suppress("MagicNumber")

package ro.agridrone.drone.dji

import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DjiTelemetryMapperTest {
    @Test
    fun mapsSimulatedDjiStateToTelemetry() {
        val state =
            mockk<DjiFlightStateSource>().also {
                every { it.latitude } returns 44.55
                every { it.longitude } returns 27.10
                every { it.altitudeM } returns 80.5f
                every { it.homeLatitude } returns 44.54
                every { it.homeLongitude } returns 27.09
                every { it.homeLocationSet } returns true
                every { it.velocityX } returns 1.5f
                every { it.velocityY } returns -2.5f
                every { it.velocityZ } returns 0.5f
                every { it.aircraftHeadDirection } returns 359
                every { it.satelliteCount } returns 17
                every { it.remainingFlightTimeS } returns 1_200
                every { it.isReturningHome } returns false
                every { it.isFlying } returns true
                every { it.isLandingMode } returns false
            }
        val battery =
            mockk<DjiBatteryStateSource>().also {
                every { it.chargeRemainingInPercent } returns 75
                every { it.voltage } returns 8_151
            }
        val context =
            DjiTelemetryContext(
                timestampMs = 1234L,
                connected = true,
                virtualStickEnabled = true,
                landing = false,
                signalLost = false,
                rcSignalPct = 80,
                gimbalPitchDeg = -90f,
            )

        val telemetry = DjiTelemetryMapper.map(state, battery, context)

        assertEquals(1234L, telemetry.timestampMs)
        assertEquals(44.55, telemetry.latitude, 1e-9)
        assertEquals(27.10, telemetry.longitude, 1e-9)
        assertEquals(80.5, telemetry.altitudeRelativeM, 1e-6)
        assertEquals(1.5, telemetry.velocityNorthMs, 1e-6)
        assertEquals(-2.5, telemetry.velocityEastMs, 1e-6)
        assertEquals(0.5, telemetry.velocityDownMs, 1e-6)
        assertEquals(359.0, telemetry.headingDeg, 1e-6)
        assertEquals(75.0, telemetry.batteryPct, 1e-6)
        assertEquals(8_151, telemetry.batteryVoltageMv)
        assertEquals(1_200, telemetry.estimatedRemainingFlightTimeS)
        assertEquals(17, telemetry.gpsSatellites)
        assertEquals(44.54, telemetry.homeLatitude, 1e-9)
        assertEquals(27.09, telemetry.homeLongitude, 1e-9)
        assertTrue(telemetry.homeRecorded)
        assertEquals(80, telemetry.rcSignalPct)
        assertFalse(telemetry.isSignalLost)
        assertTrue(telemetry.isConnected)
        assertTrue(telemetry.isFlying)
        assertTrue(telemetry.isVirtualStickEnabled)
        assertFalse(telemetry.isReturningHome)
        assertFalse(telemetry.isLanding)
        assertEquals(-90f, telemetry.gimbalPitchDeg)
    }

    @Test
    fun mapsGoingHomeAndLandingFlags() {
        val state =
            mockk<DjiFlightStateSource>(relaxed = true).also {
                every { it.latitude } returns 44.0
                every { it.longitude } returns 27.0
                every { it.altitudeM } returns 30f
                every { it.isReturningHome } returns true
                every { it.isLandingMode } returns true
            }

        val telemetry =
            DjiTelemetryMapper.map(
                flightState = state,
                batteryState = null,
                context = DjiTelemetryContext(timestampMs = 10L, connected = true, rcSignalPct = 0),
            )

        assertTrue(telemetry.isReturningHome)
        assertTrue(telemetry.isLanding)
        assertTrue(telemetry.isSignalLost)
        assertEquals(0, telemetry.batteryPct.toInt())
    }

    @Test
    fun disconnectedStateIsMappedGracefully() {
        val telemetry =
            DjiTelemetryMapper.map(
                flightState = null,
                batteryState = null,
                context =
                    DjiTelemetryContext(
                        timestampMs = 99L,
                        connected = false,
                        rcSignalPct = 0,
                        signalLost = true,
                    ),
            )

        assertFalse(telemetry.isConnected)
        assertTrue(telemetry.isSignalLost)
        assertEquals(0.0, telemetry.latitude, 0.0)
        assertEquals(0.0, telemetry.longitude, 0.0)
        assertEquals(0, telemetry.gpsSatellites)
        assertFalse(telemetry.homeRecorded)
    }
}
