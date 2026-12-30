@file:Suppress("MagicNumber")

package ro.agridrone.core.mission.safety

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import ro.agridrone.core.mission.MissionPlan
import ro.agridrone.core.mission.executor.ExecutorState
import ro.agridrone.core.mission.executor.MissionExecutor
import ro.agridrone.core.model.RunEventType
import ro.agridrone.drone.api.Telemetry
import ro.agridrone.drone.sim.SimulatedDroneController
import ro.agridrone.drone.sim.TestClock

class PreflightCheckerTest {
    private val mission = testMission()
    private val confirmations = PilotConfirmations(areaClear = true, vlos = true, windAcceptable = true)

    @Test
    fun allChecksPassWithValidInputs() {
        val report = PreflightChecker.evaluate(mission, passingTelemetry(), confirmations)

        assertTrue(report.passed)
        assertTrue(report.failed.isEmpty())
        assertEquals(PreflightCheckId.entries.size, report.checks.size)
    }

    @Test
    fun everyCheckCanFailIndividuallyAndBlocksTakeoff() {
        data class FailureCase(
            val name: String,
            val expectedId: PreflightCheckId,
            val evaluate: (MissionPlan, Telemetry) -> PreflightReport,
        )

        val failures =
            listOf(
                FailureCase(
                    "mission invalid",
                    PreflightCheckId.MISSION_VALID,
                ) { m, t -> PreflightChecker.evaluate(m, t, confirmations, missionValid = false) },
                FailureCase(
                    "mission altitude",
                    PreflightCheckId.MISSION_ALTITUDE,
                ) { m, t -> PreflightChecker.evaluate(m.copy(altitudeM = 130.0), t, confirmations) },
                FailureCase(
                    "gps",
                    PreflightCheckId.GPS_SATELLITES,
                ) { m, t -> PreflightChecker.evaluate(m, t.copy(gpsSatellites = 9), confirmations) },
                FailureCase(
                    "home",
                    PreflightCheckId.HOME_RECORDED,
                ) { m, t -> PreflightChecker.evaluate(m, t.copy(homeRecorded = false), confirmations) },
                FailureCase(
                    "battery",
                    PreflightCheckId.BATTERY_LEVEL,
                ) { m, t -> PreflightChecker.evaluate(m, t.copy(batteryPct = 89.0), confirmations) },
                FailureCase(
                    "geofence far",
                    PreflightCheckId.GEOFENCE_PROXIMITY,
                ) { m, t ->
                    val (lat, lon) = testLatLon(northM = 300.0, eastM = 0.0)
                    PreflightChecker.evaluate(m, t.copy(latitude = lat, longitude = lon), confirmations)
                },
                FailureCase(
                    "pilot area",
                    PreflightCheckId.PILOT_AREA_CLEAR,
                ) { m, t -> PreflightChecker.evaluate(m, t, confirmations.copy(areaClear = false)) },
                FailureCase(
                    "pilot vlos",
                    PreflightCheckId.PILOT_VLOS,
                ) { m, t -> PreflightChecker.evaluate(m, t, confirmations.copy(vlos = false)) },
                FailureCase(
                    "pilot wind",
                    PreflightCheckId.PILOT_WIND,
                ) { m, t -> PreflightChecker.evaluate(m, t, confirmations.copy(windAcceptable = false)) },
            )
        failures.forEach { case ->
            val report = case.evaluate(mission, passingTelemetry())
            assertFalse(report.passed, "${case.name} trebuie să blocheze decolarea")
            assertTrue(
                report.failed.any { it.id == case.expectedId },
                "${case.name} nu a raportat ${case.expectedId}",
            )
            assertTrue(report.failureSummary.isNotBlank(), "${case.name} trebuie să aibă mesaj")
        }
    }

    @Test
    fun invalidMissionAltitudeAndLimitsAreRejectedWithCorrectMessages() {
        val overLimit =
            PreflightChecker.evaluate(
                mission = testMission(maxAltitudeM = 130.0, missionAltitudeM = 100.0),
                telemetry = passingTelemetry(),
                confirmations = confirmations,
            )
        val limitCheck = overLimit.checks.first { it.id == PreflightCheckId.MISSION_ALTITUDE }
        assertFalse(limitCheck.passed)
        assertTrue(limitCheck.message.contains("120"))

        val aboveMissionLimit =
            PreflightChecker.evaluate(
                mission = testMission(maxAltitudeM = 80.0, missionAltitudeM = 95.0),
                telemetry = passingTelemetry(),
                confirmations = confirmations,
            )
        val altitudeCheck = aboveMissionLimit.checks.first { it.id == PreflightCheckId.MISSION_ALTITUDE }
        assertFalse(altitudeCheck.passed)
        assertTrue(altitudeCheck.message.contains("depășește"))
    }

    @Test
    fun resumeUsesContinueThresholdInsteadOfStartThreshold() {
        val belowResume = passingTelemetry().copy(batteryPct = 29.0)
        val failed = PreflightChecker.evaluate(mission, belowResume, confirmations, isResume = true)
        assertTrue(failed.failed.any { it.id == PreflightCheckId.BATTERY_LEVEL })
        assertTrue(
            failed.failed.first { it.id == PreflightCheckId.BATTERY_LEVEL }.message.contains("reluare"),
        )

        val aboveResume = passingTelemetry().copy(batteryPct = 30.0)
        val passed = PreflightChecker.evaluate(mission, aboveResume, confirmations, isResume = true)
        assertTrue(passed.passed)
    }

    @Test
    fun geofenceProximityAllowsDroneWithin100MetersOutside() {
        val (nearLat, nearLon) = testLatLon(northM = 120.0, eastM = 0.0)
        val near =
            PreflightChecker.evaluate(
                mission,
                passingTelemetry().copy(latitude = nearLat, longitude = nearLon),
                confirmations,
            )
        assertTrue(near.passed)

        val (farLat, farLon) = testLatLon(northM = 300.0, eastM = 0.0)
        val far =
            PreflightChecker.evaluate(
                mission,
                passingTelemetry().copy(latitude = farLat, longitude = farLon),
                confirmations,
            )
        assertFalse(far.passed)
        assertTrue(far.failuresContain(PreflightCheckId.GEOFENCE_PROXIMITY))
    }

    @Test
    fun preflightConfigCannotBeRelaxed() {
        assertThrows(IllegalArgumentException::class.java) {
            PreflightConfig(minGpsSatellites = 9)
        }
        assertThrows(IllegalArgumentException::class.java) {
            PreflightConfig(startBatteryMinPct = 80.0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            PreflightConfig(maxGeofenceDistanceM = 150.0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            PreflightConfig(hardMaxAltitudeM = 150.0)
        }
    }

    @Test
    fun executorWithPreflightGateStaysBlockedUntilChecklistPasses() =
        runBlocking {
            var confirmations = PilotConfirmations()
            val clock = TestClock()
            val simulator = SimulatedDroneController(clock = clock, config = safetySimulatorConfig())
            val journal = RecordingJournal()
            val executor =
                MissionExecutor(
                    mission = mission,
                    controller = simulator,
                    localRunId = "run-preflight",
                    journal = journal,
                    preflightGate = {
                        PreflightChecker.evaluate(
                            mission = mission,
                            telemetry = simulator.telemetry.value,
                            confirmations = confirmations,
                        )
                    },
                )
            assertTrue(simulator.connect().isSuccess)
            executor.start()
            executor.tick(clock.nowMs())

            assertEquals(ExecutorState.PREFLIGHT, executor.currentState())
            assertTrue(
                journal.events.any {
                    it.type == RunEventType.ERROR && it.details["code"] == "preflight_blocked"
                },
            )

            confirmations = PilotConfirmations(areaClear = true, vlos = true, windAcceptable = true)
            executor.tick(clock.nowMs())
            assertEquals(ExecutorState.READY, executor.currentState())
        }

    private fun PreflightReport.failuresContain(id: PreflightCheckId): Boolean = failed.any { it.id == id }
}
