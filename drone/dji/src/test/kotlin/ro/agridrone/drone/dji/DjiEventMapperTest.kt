@file:Suppress("MagicNumber")

package ro.agridrone.drone.dji

import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ro.agridrone.drone.api.DroneEvent

class DjiEventMapperTest {
    @Test
    fun goingHomeEmitsReturnToHomeEventOnlyOnTransition() {
        val state = relaxedState()
        every { state.isReturningHome } returns false
        var mapping = DjiEventMapper.map(null, input(state, timestampMs = 1_000L))
        assertTrue(mapping.events.none { it is DroneEvent.ReturnToHomeStarted })

        every { state.isReturningHome } returns true
        mapping = DjiEventMapper.map(mapping.snapshot, input(state, timestampMs = 2_000L))
        val rth = mapping.events.filterIsInstance<DroneEvent.ReturnToHomeStarted>()
        assertEquals(1, rth.size)
        assertTrue(rth.single().automatic)
        assertEquals(2_000L, rth.single().timestampMs)

        val duplicate = DjiEventMapper.map(mapping.snapshot, input(state, timestampMs = 3_000L))
        assertTrue(duplicate.events.none { it is DroneEvent.ReturnToHomeStarted })

        every { state.isReturningHome } returns false
        mapping = DjiEventMapper.map(duplicate.snapshot, input(state, timestampMs = 4_000L))
        every { state.isReturningHome } returns true
        val again = DjiEventMapper.map(mapping.snapshot, input(state, timestampMs = 5_000L))
        assertEquals(1, again.events.filterIsInstance<DroneEvent.ReturnToHomeStarted>().size)
    }

    @Test
    fun lowBatteryEmitsEventOncePerWarningEpisode() {
        val state = relaxedState()
        every { state.isLowerThanBatteryWarningThreshold } returns true
        val first = DjiEventMapper.map(null, input(state, batteryPct = 25.0, timestampMs = 1_000L))
        val lowBattery = first.events.filterIsInstance<DroneEvent.LowBattery>().single()
        assertEquals(25.0, lowBattery.batteryPct, 1e-6)
        assertEquals(30.0, lowBattery.thresholdPct, 1e-6)

        val duplicate = DjiEventMapper.map(first.snapshot, input(state, batteryPct = 24.0, timestampMs = 2_000L))
        assertTrue(duplicate.events.none { it is DroneEvent.LowBattery })

        every { state.isLowerThanBatteryWarningThreshold } returns false
        val cleared = DjiEventMapper.map(duplicate.snapshot, input(state, batteryPct = 90.0, timestampMs = 3_000L))
        every { state.isLowerThanBatteryWarningThreshold } returns true
        val again = DjiEventMapper.map(cleared.snapshot, input(state, batteryPct = 20.0, timestampMs = 4_000L))
        assertEquals(1, again.events.filterIsInstance<DroneEvent.LowBattery>().size)
    }

    @Test
    fun seriousBatteryThresholdUsesTenPercent() {
        val state = relaxedState()
        every { state.isLowerThanSeriousBatteryWarningThreshold } returns true
        val mapping = DjiEventMapper.map(null, input(state, batteryPct = 8.0, timestampMs = 500L))
        val event = mapping.events.filterIsInstance<DroneEvent.LowBattery>().single()
        assertEquals(10.0, event.thresholdPct, 1e-6)
    }

    @Test
    fun batteryThresholdBehaviorGoHomeTriggersWarning() {
        val state = relaxedState()
        every { state.batteryThresholdGoHomeOrLand } returns true
        val mapping = DjiEventMapper.map(null, input(state, batteryPct = 30.0, timestampMs = 600L))
        assertTrue(mapping.events.any { it is DroneEvent.LowBattery })
    }

    @Test
    fun signalLossAndRestoreEmitEvents() {
        val state = relaxedState()
        val connected = DjiEventMapper.map(null, input(state, signalLevel = 4, timestampMs = 1_000L))
        assertTrue(connected.events.none { it is DroneEvent.SignalLost })

        val lost = DjiEventMapper.map(connected.snapshot, input(state, signalLevel = 0, timestampMs = 2_000L))
        assertEquals(1, lost.events.filterIsInstance<DroneEvent.SignalLost>().size)
        val lostAgain = DjiEventMapper.map(lost.snapshot, input(state, signalLevel = 0, timestampMs = 3_000L))
        assertTrue(lostAgain.events.none { it is DroneEvent.SignalLost })

        val restored = DjiEventMapper.map(lostAgain.snapshot, input(state, signalLevel = 5, timestampMs = 4_000L))
        assertEquals(1, restored.events.filterIsInstance<DroneEvent.SignalRestored>().size)
    }

    @Test
    fun landingEmitsLandedEventOnlyOnTransition() {
        val state = relaxedState()
        every { state.isFlying } returns true
        val flying = DjiEventMapper.map(null, input(state, timestampMs = 1_000L))
        assertTrue(flying.events.none { it is DroneEvent.Landed })

        every { state.isFlying } returns false
        val landed = DjiEventMapper.map(flying.snapshot, input(state, timestampMs = 2_000L))
        val event = landed.events.filterIsInstance<DroneEvent.Landed>().single()
        assertEquals(2_000L, event.timestampMs)

        val duplicate = DjiEventMapper.map(landed.snapshot, input(state, timestampMs = 3_000L))
        assertTrue(duplicate.events.none { it is DroneEvent.Landed })
    }

    @Test
    fun warningsAndDiagnosticsBecomeErrorEvents() {
        val state = relaxedState()
        every { state.hasMaxAltitudeWarning } returns true
        every { state.hasWindWarning } returns true
        val diagnostics =
            listOf(
                DjiDiagnosticItem(
                    type = "BATTERY",
                    code = 123,
                    reason = "Low voltage",
                    solution = "Land",
                ),
            )
        val first =
            DjiEventMapper.map(
                null,
                input(state, timestampMs = 1_000L, diagnostics = diagnostics),
            )
        val errors = first.events.filterIsInstance<DroneEvent.Error>()
        assertEquals(3, errors.size)
        assertTrue(errors.any { it.code == "dji_max_altitude_reached" })
        assertTrue(errors.any { it.code == "dji_wind_warning" })
        assertTrue(errors.any { it.code == "dji_diagnostic_123" && it.message.contains("Low voltage") })

        val duplicate =
            DjiEventMapper.map(
                first.snapshot,
                input(state, timestampMs = 2_000L, diagnostics = diagnostics),
            )
        assertTrue(duplicate.events.none { it is DroneEvent.Error })
    }

    private fun relaxedState(): DjiFlightStateSource = mockk<DjiFlightStateSource>(relaxed = true)

    private fun input(
        state: DjiFlightStateSource,
        batteryPct: Double? = 80.0,
        signalLevel: Int? = 5,
        diagnostics: List<DjiDiagnosticItem> = emptyList(),
        timestampMs: Long,
    ): DjiEventInput =
        DjiEventInput(
            flightState = state,
            batteryPct = batteryPct,
            signalLevel = signalLevel,
            diagnostics = diagnostics,
            timestampMs = timestampMs,
        )
}
