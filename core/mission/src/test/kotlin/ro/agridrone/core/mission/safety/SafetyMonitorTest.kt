@file:Suppress("LongMethod", "MagicNumber")

package ro.agridrone.core.mission.safety

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import ro.agridrone.core.mission.executor.ExecutorSnapshot
import ro.agridrone.core.mission.executor.ExecutorSnapshotStore
import ro.agridrone.core.mission.executor.ExecutorState
import ro.agridrone.core.mission.executor.MissionExecutor
import ro.agridrone.core.model.RunEventType
import ro.agridrone.drone.api.DroneEvent
import ro.agridrone.drone.api.VelocityCommand
import ro.agridrone.drone.sim.SimulatedDroneController
import ro.agridrone.drone.sim.SimulatorFaults
import ro.agridrone.drone.sim.TestClock

class SafetyMonitorTest {
    @Test
    fun signalLossStopsVirtualStickWithin200MsAndJournalsEvent() =
        runBlocking {
            val clock = TestClock()
            val simulator = SimulatedDroneController(clock = clock, config = safetySimulatorConfig())
            val journal = RecordingJournal()
            val monitor = SafetyMonitor(testMission(), simulator, journal)
            assertTrue(simulator.connect().isSuccess)
            assertTrue(simulator.takeOff().isSuccess)
            assertTrue(simulator.enableVirtualStick().isSuccess)
            simulator.sendVelocity(VelocityCommand(northMs = 2.0))
            monitor.tick(clock.nowMs())
            clock.advanceBy(100)
            monitor.tick(clock.nowMs())
            assertTrue(simulator.telemetry.value.isVirtualStickEnabled)

            simulator.injectSignalLoss(true)
            val lostAt = clock.nowMs()
            clock.advanceBy(100)
            monitor.tick(clock.nowMs())

            assertTrue(clock.nowMs() - lostAt <= 200)
            assertFalse(simulator.telemetry.value.isVirtualStickEnabled)
            assertTrue(journal.events.any { it.type == RunEventType.SIGNAL_LOST })
            assertTrue(
                simulator.eventHistory().any {
                    it is DroneEvent.ReturnToHomeStarted && it.automatic
                },
            )
        }

    @Test
    fun windGeofenceBreachPausesWithin200MsThenRthAfter10Seconds() =
        runBlocking {
            val mission = testMission(geofenceHalfM = 10.0)
            val clock = TestClock()
            val simulator =
                SimulatedDroneController(
                    clock = clock,
                    config = safetySimulatorConfig(),
                    faults = SimulatorFaults(constantWindNorthMs = 5.0, seed = 1L),
                )
            val journal = RecordingJournal()
            val directives = mutableListOf<Pair<Long, SafetyDirective>>()
            val monitor =
                SafetyMonitor(
                    mission = mission,
                    controller = simulator,
                    journal = journal,
                    directiveHandler = { directive -> directives += clock.nowMs() to directive },
                )
            assertTrue(simulator.connect().isSuccess)
            assertTrue(simulator.takeOff().isSuccess)
            assertTrue(simulator.enableVirtualStick().isSuccess)

            var firstBreachConditionAtMs: Long? = null
            var breachEventAtMs: Long? = null
            var pauseObservedAtMs: Long? = null
            var iteration = 0
            while (iteration < 400) {
                clock.advanceBy(100)
                val telemetry = simulator.telemetry.value
                val status =
                    GeofenceMath.status(telemetry.latitude, telemetry.longitude, mission.geofence)
                if (firstBreachConditionAtMs == null &&
                    (!status.inside || status.distanceToBoundaryM <= 2.0)
                ) {
                    firstBreachConditionAtMs = clock.nowMs()
                }
                monitor.tick(clock.nowMs())
                if (breachEventAtMs == null) {
                    val event = journal.events.firstOrNull { it.type == RunEventType.GEOFENCE_BREACH }
                    if (event != null) {
                        breachEventAtMs = event.timestampMs
                        if (!simulator.telemetry.value.isVirtualStickEnabled) {
                            pauseObservedAtMs = clock.nowMs()
                        }
                    }
                }
                if (breachEventAtMs != null && pauseObservedAtMs != null) {
                    break
                }
                iteration += 1
            }

            assertNotNull(firstBreachConditionAtMs)
            assertNotNull(breachEventAtMs)
            assertNotNull(pauseObservedAtMs)
            val breachStart = firstBreachConditionAtMs!!
            val breachEvent = breachEventAtMs!!
            val pauseAt = pauseObservedAtMs!!
            assertTrue(breachEvent - breachStart <= 200)
            assertTrue(pauseAt - breachStart <= 200)

            repeat(120) {
                clock.advanceBy(100)
                monitor.tick(clock.nowMs())
            }
            val rth = directives.firstOrNull { (_, d) -> d is SafetyDirective.Rth }
            assertNotNull(rth)
            val rthAt = rth!!.first
            val delay = rthAt - breachEvent
            assertTrue(delay >= 10_000 && delay <= 10_300, "RTH a întârziat $delay ms")
        }

    @Test
    fun pilotInterventionCancelsGeofenceAutoRth() =
        runBlocking {
            val mission = testMission(geofenceHalfM = 10.0)
            val clock = TestClock()
            val simulator =
                SimulatedDroneController(
                    clock = clock,
                    config = safetySimulatorConfig(),
                    faults = SimulatorFaults(constantWindNorthMs = 5.0, seed = 2L),
                )
            val journal = RecordingJournal()
            val directives = mutableListOf<SafetyDirective>()
            val monitor =
                SafetyMonitor(
                    mission = mission,
                    controller = simulator,
                    journal = journal,
                    directiveHandler = { directives += it },
                )
            assertTrue(simulator.connect().isSuccess)
            assertTrue(simulator.takeOff().isSuccess)
            assertTrue(simulator.enableVirtualStick().isSuccess)
            var breached = false
            var iteration = 0
            while (iteration < 400) {
                clock.advanceBy(100)
                monitor.tick(clock.nowMs())
                if (journal.events.any { it.type == RunEventType.GEOFENCE_BREACH }) {
                    breached = true
                    break
                }
                iteration += 1
            }
            assertTrue(breached)

            monitor.notifyPilotIntervention()
            repeat(120) {
                clock.advanceBy(100)
                monitor.tick(clock.nowMs())
            }
            assertTrue(directives.none { it is SafetyDirective.Rth })
            assertTrue(
                simulator.eventHistory().none { it is DroneEvent.ReturnToHomeStarted },
            )
        }

    @Test
    fun staleTelemetryHoversAfterOneSecondThenRthAfterTwoSeconds() =
        runBlocking {
            val clock = TestClock()
            val simulator = SimulatedDroneController(clock = clock, config = safetySimulatorConfig())
            val journal = RecordingJournal()
            val directives = mutableListOf<Pair<Long, SafetyDirective>>()
            val monitor =
                SafetyMonitor(
                    mission = testMission(),
                    controller = simulator,
                    journal = journal,
                    directiveHandler = { directive -> directives += clock.nowMs() to directive },
                )
            assertTrue(simulator.connect().isSuccess)
            assertTrue(simulator.takeOff().isSuccess)
            assertTrue(simulator.enableVirtualStick().isSuccess)
            simulator.sendVelocity(VelocityCommand(northMs = 2.0))
            repeat(5) {
                clock.advanceBy(100)
                monitor.tick(clock.nowMs())
            }
            simulator.setTelemetryFrozen(true)
            val frozenAt = clock.nowMs()

            repeat(25) {
                clock.advanceBy(100)
                monitor.tick(clock.nowMs())
            }

            val pause =
                directives.firstOrNull { (_, d) ->
                    d is SafetyDirective.Pause && d.rule == SafetyRule.TELEMETRY_STALE
                }
            val rth =
                directives.firstOrNull { (_, d) ->
                    d is SafetyDirective.Rth && d.rule == SafetyRule.TELEMETRY_STALE
                }
            assertNotNull(pause)
            assertNotNull(rth)
            val pauseDelay = pause!!.first - frozenAt
            val rthDelay = rth!!.first - frozenAt

            assertTrue(pauseDelay in 900L..1_300L, "hover la $pauseDelay ms")
            assertTrue(rthDelay in 1_900L..2_300L, "RTH la $rthDelay ms")
            assertTrue(
                journal.events.any { it.details["code"] == "telemetry_stale_hover" },
            )
            assertTrue(
                journal.events.any { it.details["code"] == "telemetry_stale_rth" },
            )
            assertTrue(
                simulator.eventHistory().any { it is DroneEvent.ReturnToHomeStarted },
            )
        }

    @Test
    fun batteryDropTriggersRthAndSavesResumePoint() =
        runBlocking {
            val mission = testMission(pointCount = 3)
            val clock = TestClock()
            val simulator = SimulatedDroneController(clock = clock, config = safetySimulatorConfig())
            val journal = RecordingJournal()
            val snapshotStore = InMemorySnapshotStore()
            val executor =
                MissionExecutor(
                    mission = mission,
                    controller = simulator,
                    localRunId = "run-battery-safety",
                    journal = journal,
                    snapshotStore = snapshotStore,
                )
            val monitor =
                SafetyMonitor(
                    mission = mission,
                    controller = simulator,
                    journal = journal,
                    progressProvider = { executor.currentSnapshot().nextPointIndex },
                    directiveHandler = { directive ->
                        when (directive) {
                            is SafetyDirective.BatterySwap ->
                                executor.safetyBatterySwap(directive.resumePointIndex)
                            is SafetyDirective.Pause -> executor.safetyPause()
                            is SafetyDirective.Rth -> executor.safetyRth()
                            is SafetyDirective.Descend -> Unit
                        }
                    },
                )
            assertTrue(simulator.connect().isSuccess)
            executor.start()
            executor.tick(clock.nowMs())
            executor.confirmTakeoff()
            executor.tick(clock.nowMs())
            var ticks = 0
            while (executor.currentState() != ExecutorState.GOTO_POINT && ticks < 5_000) {
                clock.advanceBy(100)
                monitor.tick(clock.nowMs())
                executor.tick(clock.nowMs())
                ticks += 1
            }
            assertEquals(ExecutorState.GOTO_POINT, executor.currentState())

            simulator.replaceBattery(50.0)
            simulator.injectBatteryDrop(20.0)
            monitor.tick(clock.nowMs())
            executor.tick(clock.nowMs())

            assertEquals(ExecutorState.RTH, executor.currentState())
            assertTrue(simulator.telemetry.value.isReturningHome)
            val batteryEvent = journal.events.first { it.type == RunEventType.BATTERY_SWAP_REQUIRED }
            assertEquals(0, batteryEvent.pointIndex)
            assertEquals(1, journal.events.count { it.type == RunEventType.BATTERY_SWAP_REQUIRED })
            val snapshot = snapshotStore.load("run-battery-safety")
            assertNotNull(snapshot)
            assertEquals(0, snapshot!!.resumePointIndex)
        }

    @Test
    fun distanceBeyondMaxDistancePausesFlight() =
        runBlocking {
            val mission = testMission(maxDistanceM = 20.0)
            val clock = TestClock()
            val simulator = SimulatedDroneController(clock = clock, config = safetySimulatorConfig())
            val journal = RecordingJournal()
            val directives = mutableListOf<SafetyDirective>()
            val monitor =
                SafetyMonitor(
                    mission = mission,
                    controller = simulator,
                    journal = journal,
                    directiveHandler = { directives += it },
                )
            assertTrue(simulator.connect().isSuccess)
            assertTrue(simulator.takeOff().isSuccess)
            assertTrue(simulator.enableVirtualStick().isSuccess)
            simulator.sendVelocity(VelocityCommand(northMs = 5.0))
            var iteration = 0
            while (iteration < 200) {
                clock.advanceBy(100)
                monitor.tick(clock.nowMs())
                if (journal.events.any { it.details["code"] == "distance_exceeded" }) {
                    break
                }
                iteration += 1
            }

            assertTrue(journal.events.any { it.details["code"] == "distance_exceeded" })
            assertTrue(
                directives.any {
                    it is SafetyDirective.Pause && it.rule == SafetyRule.DISTANCE_EXCEEDED
                },
            )
            assertFalse(simulator.telemetry.value.isVirtualStickEnabled)
        }

    @Test
    fun altitudeAboveLimitDescendsToLimit() =
        runBlocking {
            val mission = testMission(maxAltitudeM = 10.0, missionAltitudeM = 5.0)
            val clock = TestClock()
            val simulator =
                SimulatedDroneController(
                    clock = clock,
                    config =
                        safetySimulatorConfig().copy(
                            maxVerticalSpeedMs = 4.0,
                        ),
                )
            val journal = RecordingJournal()
            val directives = mutableListOf<SafetyDirective>()
            val monitor =
                SafetyMonitor(
                    mission = mission,
                    controller = simulator,
                    journal = journal,
                    directiveHandler = { directives += it },
                )
            assertTrue(simulator.connect().isSuccess)
            assertTrue(simulator.takeOff().isSuccess)
            assertTrue(simulator.enableVirtualStick().isSuccess)
            simulator.sendVelocity(VelocityCommand(downMs = -4.0))
            var ticks = 0
            while (simulator.telemetry.value.altitudeRelativeM < 13.0 && ticks < 200) {
                clock.advanceBy(100)
                ticks += 1
            }
            val peakAltitude = simulator.telemetry.value.altitudeRelativeM
            assertTrue(peakAltitude > 13.0)

            monitor.tick(clock.nowMs())
            assertTrue(journal.events.any { it.details["code"] == "altitude_exceeded" })
            assertTrue(
                directives.any {
                    it is SafetyDirective.Descend && it.targetAltitudeM == 10.0
                },
            )
            repeat(40) {
                clock.advanceBy(100)
                monitor.tick(clock.nowMs())
            }
            assertTrue(
                simulator.telemetry.value.altitudeRelativeM <= 10.5,
                "Altitudinea a rămas ${simulator.telemetry.value.altitudeRelativeM}",
            )
        }

    @Test
    fun pilotPauseDuringCaptureStopsNextPhoto() =
        runBlocking {
            val mission = testMission(pointCount = 2)
            val clock = TestClock()
            val simulator = SimulatedDroneController(clock = clock, config = safetySimulatorConfig())
            val journal = RecordingJournal()
            val executor = MissionExecutor(mission, simulator, "run-pause-capture", journal)
            assertTrue(simulator.connect().isSuccess)
            executor.start()
            executor.tick(clock.nowMs())
            executor.confirmTakeoff()
            executor.tick(clock.nowMs())
            var ticks = 0
            while (executor.currentState() != ExecutorState.CAPTURE && ticks < 5_000) {
                clock.advanceBy(100)
                executor.tick(clock.nowMs())
                ticks += 1
            }
            assertEquals(ExecutorState.CAPTURE, executor.currentState())
            assertEquals(0, journal.events.count { it.type == RunEventType.PHOTO_TAKEN })

            executor.pause()
            clock.advanceBy(100)
            executor.tick(clock.nowMs())
            assertEquals(ExecutorState.PAUSED, executor.currentState())
            repeat(20) {
                clock.advanceBy(100)
                executor.tick(clock.nowMs())
            }
            assertEquals(0, journal.events.count { it.type == RunEventType.PHOTO_TAKEN })

            executor.resume()
            executor.tick(clock.nowMs())
            var afterResume = 0
            while (!executor.isTerminal() && afterResume < 10_000) {
                clock.advanceBy(100)
                executor.tick(clock.nowMs())
                afterResume += 1
            }
            assertEquals(ExecutorState.DONE, executor.currentState())
            val photos =
                journal.events
                    .filter { it.type == RunEventType.PHOTO_TAKEN }
                    .mapNotNull { it.pointIndex }
            assertEquals(listOf(0, 1), photos)
            assertTrue(journal.events.any { it.type == RunEventType.PAUSED })
            assertTrue(journal.events.any { it.type == RunEventType.PILOT_OVERRIDE })
        }

    @Test
    fun safetyThresholdsCannotBeRelaxedOrDisabled() {
        assertThrows(IllegalArgumentException::class.java) {
            SafetyConfig(geofenceRthDelayMs = 20_000L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            SafetyConfig(telemetryStaleHoverMs = 2_000L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            SafetyConfig(telemetryStaleRthMs = 3_000L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            SafetyConfig(geofenceBufferM = 1.0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            SafetyConfig(maxAltitudeM = 200.0)
        }
        assertTrue(
            SafetyConfig::class.java.declaredFields.none {
                it.name.contains("enable", ignoreCase = true)
            },
        )
    }

    private class InMemorySnapshotStore : ExecutorSnapshotStore {
        private val snapshots = mutableMapOf<String, ExecutorSnapshot>()

        override suspend fun save(snapshot: ExecutorSnapshot) {
            snapshots[snapshot.localRunId] = snapshot
        }

        override suspend fun load(localRunId: String): ExecutorSnapshot? = snapshots[localRunId]

        override suspend fun findForMission(missionId: String): ExecutorSnapshot? =
            snapshots.values.filter { it.missionId == missionId }.maxByOrNull { it.updatedAtMs }
    }
}
