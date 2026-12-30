@file:Suppress("MagicNumber")

package ro.agridrone.drone.sim

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import ro.agridrone.drone.api.DroneEvent
import ro.agridrone.drone.api.PhotoRefusedException
import ro.agridrone.drone.api.Telemetry
import ro.agridrone.drone.api.VelocityCommand
import kotlin.math.cos

class SimulatedDroneControllerTest {
    @Test
    fun northCommandFiveMetersPerSecondForTenSeconds() =
        runBlocking {
            val config = SimulatorConfig()
            withController(config = config) { clock, controller ->
                assertTrue(controller.connect().isSuccess)
                assertTrue(controller.takeOff().isSuccess)
                assertTrue(controller.enableVirtualStick().isSuccess)
                controller.sendVelocity(VelocityCommand(northMs = 5.0))

                clock.advanceBy(10_000)

                val telemetry = controller.telemetry.value
                assertEquals(50.0, northMeters(telemetry, config), 3.0)
                assertEquals(0.0, eastMeters(telemetry, config), 0.5)
                assertTrue(telemetry.isFlying)
                assertTrue(telemetry.isVirtualStickEnabled)
            }
        }

    @Test
    fun photoWithinTwoSecondsIsRefused() =
        runBlocking {
            val config = SimulatorConfig(photoLatencyMs = 0L)
            withController(config = config) { clock, controller ->
                assertTrue(controller.connect().isSuccess)
                assertTrue(controller.shootPhoto().isSuccess)

                clock.advanceBy(1_500)
                val refused = controller.shootPhoto()

                assertTrue(refused.isFailure)
                assertTrue(refused.exceptionOrNull() is PhotoRefusedException)

                clock.advanceBy(500)
                assertTrue(controller.shootPhoto().isSuccess)
                assertEquals(
                    2,
                    controller.eventHistory().filterIsInstance<DroneEvent.PhotoTaken>().size,
                )
            }
        }

    @Test
    fun photoLatencyAdvancesSimulatedTime() =
        runBlocking {
            val config = SimulatorConfig(photoLatencyMs = 800L)
            withController(config = config) { clock, controller ->
                assertTrue(controller.connect().isSuccess)

                val result = controller.shootPhoto()

                assertTrue(result.isSuccess)
                assertEquals(800L, clock.nowMs())
                assertEquals(800L, result.getOrThrow().timestampMs)
                assertEquals("DJI_0001.JPG", result.getOrThrow().fileName)
                assertTrue(controller.eventHistory().single() is DroneEvent.PhotoTaken)
            }
        }

    @Test
    fun injectedPhotoRefusalReturnsErrorAndEmitsEvent() =
        runBlocking {
            val config = SimulatorConfig(photoLatencyMs = 0L)
            withController(config = config) { _, controller ->
                assertTrue(controller.connect().isSuccess)
                controller.injectPhotoRefusals(1)

                val refused = controller.shootPhoto()

                assertTrue(refused.isFailure)
                assertTrue(refused.exceptionOrNull() is PhotoRefusedException)
                assertTrue(controller.eventHistory().single() is DroneEvent.PhotoRefused)
                assertTrue(controller.shootPhoto().isSuccess)
            }
        }

    @Test
    fun lowBatteryThresholdEmitsEventAndStartsAutomaticRth() =
        runBlocking {
            val config =
                SimulatorConfig(
                    initialBatteryPct = 100.0,
                    lowBatteryThresholdPct = 30.0,
                    batteryDrainBasePctPerSecond = 1.0,
                )
            withController(config = config) { clock, controller ->
                val lowBatteryDeferred =
                    async(start = CoroutineStart.UNDISPATCHED) {
                        controller.events.filterIsInstance<DroneEvent.LowBattery>().first()
                    }
                assertTrue(controller.connect().isSuccess)
                assertTrue(controller.takeOff().isSuccess)
                assertTrue(controller.enableVirtualStick().isSuccess)
                controller.sendVelocity(VelocityCommand(downMs = -2.0))
                clock.advanceBy(5_000)
                assertTrue(controller.telemetry.value.altitudeRelativeM > 5.0)
                assertTrue(controller.disableVirtualStick().isSuccess)

                clock.advanceBy(75_000)

                val lowBattery = lowBatteryDeferred.await()
                assertTrue(lowBattery.batteryPct <= config.lowBatteryThresholdPct)
                assertEquals(30.0, lowBattery.thresholdPct, 0.001)
                assertTrue(
                    controller.eventHistory().count { it is DroneEvent.LowBattery } == 1,
                )
                assertTrue(
                    controller
                        .eventHistory()
                        .filterIsInstance<DroneEvent.ReturnToHomeStarted>()
                        .any { it.automatic },
                )
            }
        }

    @Test
    fun suddenBatteryDropTriggersLowBatteryAndRth() =
        runBlocking {
            withController { clock, controller ->
                assertTrue(controller.connect().isSuccess)
                assertTrue(controller.takeOff().isSuccess)
                assertTrue(controller.enableVirtualStick().isSuccess)
                controller.sendVelocity(VelocityCommand(downMs = -2.0))
                clock.advanceBy(5_000)

                controller.injectBatteryDrop(20.0)

                val telemetry = controller.telemetry.value
                assertEquals(20.0, telemetry.batteryPct, 0.001)
                assertTrue(
                    controller.eventHistory().any {
                        it is DroneEvent.LowBattery && it.batteryPct <= 20.0
                    },
                )
                assertTrue(
                    controller
                        .eventHistory()
                        .filterIsInstance<DroneEvent.ReturnToHomeStarted>()
                        .any { it.automatic },
                )
                assertTrue(telemetry.isReturningHome)
            }
        }

    @Test
    fun signalLossStopsVirtualStickAndEmitsEvent() =
        runBlocking {
            withController { clock, controller ->
                assertTrue(controller.connect().isSuccess)
                assertTrue(controller.takeOff().isSuccess)
                assertTrue(controller.enableVirtualStick().isSuccess)
                controller.sendVelocity(VelocityCommand(northMs = 5.0))
                clock.advanceBy(1_000)

                controller.injectSignalLoss(true)

                val telemetry = controller.telemetry.value
                assertFalse(telemetry.isVirtualStickEnabled)
                assertTrue(telemetry.isSignalLost)
                assertFalse(telemetry.isConnected)
                assertEquals(0, telemetry.rcSignalPct)
                assertTrue(controller.eventHistory().any { it is DroneEvent.SignalLost })
                assertTrue(
                    controller
                        .eventHistory()
                        .filterIsInstance<DroneEvent.ReturnToHomeStarted>()
                        .any { it.automatic },
                )
            }
        }

    @Test
    fun pilotOverrideStopsVirtualStick() =
        runBlocking {
            withController { clock, controller ->
                assertTrue(controller.connect().isSuccess)
                assertTrue(controller.takeOff().isSuccess)
                assertTrue(controller.enableVirtualStick().isSuccess)
                controller.sendVelocity(VelocityCommand(northMs = 5.0))
                clock.advanceBy(1_000)

                controller.injectPilotOverride("Pauză pilot")

                assertFalse(controller.telemetry.value.isVirtualStickEnabled)
                val event = controller.eventHistory().filterIsInstance<DroneEvent.PilotOverride>().single()
                assertEquals("Pauză pilot", event.reason)
            }
        }

    @Test
    fun thirtyMinuteSimulationRunsUnderFiveSeconds() =
        runBlocking {
            val config = SimulatorConfig(batteryDrainBasePctPerSecond = 0.0)
            withController(config = config) { clock, controller ->
                assertTrue(controller.connect().isSuccess)
                assertTrue(controller.takeOff().isSuccess)

                val startNs = System.nanoTime()
                clock.advanceBy(30 * 60 * 1_000L)
                val elapsedMs = (System.nanoTime() - startNs) / 1_000_000

                assertTrue(elapsedMs < 5_000, "Simularea de 30 min a durat $elapsedMs ms")
                assertEquals(30 * 60 * 1_000L, controller.telemetry.value.timestampMs)
            }
        }

    @Test
    fun combinedFaultsAreDeterministicWithFixedSeed() =
        runBlocking {
            val first = runFaultScenario(seed = 42L)
            val second = runFaultScenario(seed = 42L)
            val otherSeed = runFaultScenario(seed = 43L)

            assertEquals(first, second)
            assertEquals(first.events, second.events)
            assertNotEquals(first.telemetry.latitude, otherSeed.telemetry.latitude)
            assertTrue(first.events.any { it is DroneEvent.SignalLost })
            assertTrue(first.events.any { it is DroneEvent.SignalRestored })
            assertTrue(first.events.any { it is DroneEvent.LowBattery })
            assertTrue(first.events.any { it is DroneEvent.PilotOverride })
            assertTrue(first.photoRefused)
        }

    @Test
    fun trackExportsAsLineStringGeoJson() =
        runBlocking {
            withController { clock, controller ->
                assertTrue(controller.connect().isSuccess)
                assertTrue(controller.takeOff().isSuccess)
                assertTrue(controller.enableVirtualStick().isSuccess)
                controller.sendVelocity(VelocityCommand(northMs = 3.0))
                clock.advanceBy(3_000)

                val geoJson =
                    Json.parseToJsonElement(controller.exportTrackGeoJson()).jsonObject
                val geometry = geoJson.getValue("geometry").jsonObject
                val coordinates = geometry.getValue("coordinates").jsonArray

                assertEquals("Feature", geoJson.getValue("type").jsonPrimitive.content)
                assertEquals("LineString", geometry.getValue("type").jsonPrimitive.content)
                assertTrue(coordinates.size >= 2)
            }
        }

    private suspend fun runFaultScenario(seed: Long): ScenarioResult =
        withController(
            faults =
                SimulatorFaults(
                    constantWindNorthMs = 2.0,
                    constantWindEastMs = 1.0,
                    gustAmplitudeMs = 1.5,
                    gustPeriodMs = 4_000L,
                    gpsNoiseMeters = 1.2,
                    signalLossAtMs = 5_000L,
                    signalLossDurationMs = 2_000L,
                    batteryDropAtMs = 8_000L,
                    batteryDropToPct = 25.0,
                    pilotOverrideAtMs = 12_000L,
                    photoRefusals = 1,
                    seed = seed,
                ),
        ) { clock, controller ->
            assertTrue(controller.connect().isSuccess)
            assertTrue(controller.takeOff().isSuccess)
            assertTrue(controller.enableVirtualStick().isSuccess)
            controller.sendVelocity(VelocityCommand(northMs = 4.0, eastMs = 1.0, downMs = -1.0))
            clock.advanceBy(3_000)
            val photoRefused = controller.shootPhoto().isFailure
            clock.advanceBy(15_000)
            ScenarioResult(
                photoRefused = photoRefused,
                telemetry = controller.telemetry.value,
                events = controller.eventHistory(),
            )
        }

    private suspend fun <T> withController(
        config: SimulatorConfig = SimulatorConfig(),
        faults: SimulatorFaults = SimulatorFaults(),
        block: suspend (TestClock, SimulatedDroneController) -> T,
    ): T {
        val clock = TestClock()
        val controller = SimulatedDroneController(clock = clock, config = config, faults = faults)
        return try {
            block(clock, controller)
        } finally {
            controller.close()
        }
    }

    private fun northMeters(
        telemetry: Telemetry,
        config: SimulatorConfig,
    ): Double = (telemetry.latitude - config.homeLatitude) * METERS_PER_DEGREE_LAT

    private fun eastMeters(
        telemetry: Telemetry,
        config: SimulatorConfig,
    ): Double =
        (telemetry.longitude - config.homeLongitude) *
            METERS_PER_DEGREE_LAT *
            cos(Math.toRadians(config.homeLatitude))

    private data class ScenarioResult(
        val photoRefused: Boolean,
        val telemetry: Telemetry,
        val events: List<DroneEvent>,
    )

    private companion object {
        const val METERS_PER_DEGREE_LAT = 111_320.0
    }
}
