@file:Suppress("LongMethod", "MagicNumber")

package ro.agridrone.core.mission.executor

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import ro.agridrone.core.mission.BatterySplit
import ro.agridrone.core.mission.GeoPoint
import ro.agridrone.core.mission.GeoPolygon
import ro.agridrone.core.mission.MissionEstimates
import ro.agridrone.core.mission.MissionLeg
import ro.agridrone.core.mission.MissionLimits
import ro.agridrone.core.mission.MissionPlan
import ro.agridrone.core.mission.PhotoPoint
import ro.agridrone.core.model.RunEventType
import ro.agridrone.drone.sim.SimulatedDroneController
import ro.agridrone.drone.sim.SimulatorConfig
import ro.agridrone.drone.sim.SimulatorFaults
import ro.agridrone.drone.sim.TestClock
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.random.Random

class MissionExecutorTest {
    @Test
    fun twoHundredPointsNoWindAllPhotosWithinTolerance() =
        runBlocking {
            val mission = syntheticMission(pointCount = 200, speedMs = 6.0)
            val journal = RecordingJournal()
            val clock = TestClock()
            val simulator =
                SimulatedDroneController(
                    clock = clock,
                    config = testSimulatorConfig(),
                    faults = SimulatorFaults(seed = 1L),
                )
            val executor = MissionExecutor(mission, simulator, "run-200", journal)
            assertTrue(simulator.connect().isSuccess)
            executor.start()
            executor.tick(clock.nowMs())
            assertEquals(ExecutorState.READY, executor.currentState())
            executor.confirmTakeoff()
            executor.tick(clock.nowMs())
            driveUntilTerminal(executor, clock)

            assertEquals(ExecutorState.DONE, executor.currentState())
            val photos = journal.events.filter { it.type == RunEventType.PHOTO_TAKEN }
            assertEquals(200, photos.size)
            photos.forEach { event ->
                val point = mission.photoPoints.first { it.index == event.pointIndex }
                val lat = event.details.getValue("latitude").toDouble()
                val lon = event.details.getValue("longitude").toDouble()
                val distance = horizontalDistanceMeters(lat, lon, point.lat, point.lon)
                assertTrue(distance < 1.5, "Poza pentru punctul ${point.index} e la $distance m")
            }
        }

    @Test
    fun constantWindAndGustsKeepPhotosWithinToleranceAndInsideGeofence() =
        runBlocking {
            val mission = syntheticMission(pointCount = 200, speedMs = 10.0)
            val journal = RecordingJournal()
            val clock = TestClock()
            val simulator =
                SimulatedDroneController(
                    clock = clock,
                    config = testSimulatorConfig(),
                    faults =
                        SimulatorFaults(
                            constantWindNorthMs = 6.0,
                            gustAmplitudeMs = 1.5,
                            gustPeriodMs = 4_000L,
                            seed = 9L,
                        ),
                )
            val executor = MissionExecutor(mission, simulator, "run-wind", journal)
            assertTrue(simulator.connect().isSuccess)
            executor.start()
            executor.tick(clock.nowMs())
            executor.confirmTakeoff()
            executor.tick(clock.nowMs())

            var maxOutsideGeofence = false
            driveUntilTerminal(executor, clock) {
                val telemetry = simulator.telemetry.value
                if (!inRectangleGeofence(telemetry.latitude, telemetry.longitude, mission.geofence)) {
                    maxOutsideGeofence = true
                }
            }

            assertEquals(ExecutorState.DONE, executor.currentState())
            assertFalse(maxOutsideGeofence, "Drona a ieșit din geofence")
            val photos = journal.events.filter { it.type == RunEventType.PHOTO_TAKEN }
            assertEquals(200, photos.size)
            photos.forEach { event ->
                val point = mission.photoPoints.first { it.index == event.pointIndex }
                val lat = event.details.getValue("latitude").toDouble()
                val lon = event.details.getValue("longitude").toDouble()
                val distance = horizontalDistanceMeters(lat, lon, point.lat, point.lon)
                assertTrue(distance < 2.5, "Poza ${point.index} e la $distance m cu vânt")
            }
        }

    @Test
    fun gpsNoiseDoesNotOscillateMoreThanTwicePerPoint() =
        runBlocking {
            val mission = syntheticMission(pointCount = 30, speedMs = 6.0)
            val journal = RecordingJournal()
            val clock = TestClock()
            val simulator =
                SimulatedDroneController(
                    clock = clock,
                    config = testSimulatorConfig(),
                    faults = SimulatorFaults(gpsNoiseMeters = 1.5, seed = 7L),
                )
            val executor = MissionExecutor(mission, simulator, "run-noise", journal)
            assertTrue(simulator.connect().isSuccess)
            executor.start()
            executor.tick(clock.nowMs())
            executor.confirmTakeoff()
            executor.tick(clock.nowMs())

            val signsByPoint = mutableMapOf<Int, MutableList<Int>>()
            driveUntilTerminal(executor, clock) {
                val state = executor.currentState()
                if (state == ExecutorState.GOTO_POINT || state == ExecutorState.CAPTURE) {
                    val telemetry = simulator.telemetry.value
                    val pointIndex = executor.currentSnapshot().nextPointIndex
                    val point = mission.photoPoints.firstOrNull { it.index == pointIndex } ?: return@driveUntilTerminal
                    val direction = fixedSegmentDirection(mission, point)
                    val projection =
                        telemetry.velocityNorthMs * direction.first +
                            telemetry.velocityEastMs * direction.second
                    val sign =
                        when {
                            projection > 0.1 -> 1
                            projection < -0.1 -> -1
                            else -> 0
                        }
                    if (sign != 0) {
                        signsByPoint.getOrPut(pointIndex) { mutableListOf() }.add(sign)
                    }
                }
            }

            assertEquals(ExecutorState.DONE, executor.currentState())
            val reversals =
                signsByPoint.mapValues { (_, signs) ->
                    signs.zipWithNext().count { (a, b) -> a != b }
                }
            reversals.forEach { (point, count) ->
                assertTrue(count <= 2, "Punctul $point are $count schimbări de sens")
            }
        }

    @Test
    fun threePhotoRefusalsMarkPointMissedAndContinue() =
        runBlocking {
            val mission = syntheticMission(pointCount = 3, speedMs = 6.0)
            val journal = RecordingJournal()
            val clock = TestClock()
            val simulator =
                SimulatedDroneController(
                    clock = clock,
                    config = testSimulatorConfig(photoLatencyMs = 0L),
                    faults = SimulatorFaults(seed = 2L),
                )
            val executor = MissionExecutor(mission, simulator, "run-refused", journal)
            assertTrue(simulator.connect().isSuccess)
            simulator.injectPhotoRefusals(3)
            executor.start()
            executor.tick(clock.nowMs())
            executor.confirmTakeoff()
            executor.tick(clock.nowMs())
            driveUntilTerminal(executor, clock)

            assertEquals(ExecutorState.DONE, executor.currentState())
            val photos = journal.events.filter { it.type == RunEventType.PHOTO_TAKEN }.mapNotNull { it.pointIndex }
            assertEquals(listOf(1, 2), photos)
            val missed = journal.events.filter { it.details["code"] == "photo_missed" }
            assertEquals(1, missed.size)
            assertEquals(0, missed.single().pointIndex)
            assertTrue(executor.currentSnapshot().missedPointIndices.contains(0))
        }

    @Test
    fun batterySplitReturnsHomeAndResumesRemainingPointsWithoutDuplicates() =
        runBlocking {
            val mission =
                syntheticMission(
                    pointCount = 5,
                    cols = 5,
                    speedMs = 6.0,
                    batterySplits = listOf(BatterySplit(1, 0, 1), BatterySplit(2, 2, 4)),
                )
            val journal = RecordingJournal()
            val clock = TestClock()
            val simulator =
                SimulatedDroneController(
                    clock = clock,
                    config = testSimulatorConfig(),
                    faults = SimulatorFaults(seed = 3L),
                )
            val executor = MissionExecutor(mission, simulator, "run-battery", journal)
            assertTrue(simulator.connect().isSuccess)
            executor.start()
            executor.tick(clock.nowMs())
            executor.confirmTakeoff()
            executor.tick(clock.nowMs())

            driveUntil(executor, clock) { executor.currentState() == ExecutorState.BATTERY_SWAP }
            val photosBeforeSwap =
                journal.events
                    .filter { it.type == RunEventType.PHOTO_TAKEN }
                    .mapNotNull { it.pointIndex }
            assertEquals(listOf(0, 1), photosBeforeSwap)
            val swapEvent = journal.events.first { it.type == RunEventType.BATTERY_SWAP_REQUIRED }
            assertEquals(2, swapEvent.pointIndex)
            assertEquals("2", swapEvent.details["resume_point"])

            simulator.replaceBattery(100.0)
            executor.confirmBatterySwap()
            executor.tick(clock.nowMs())
            assertEquals(ExecutorState.READY, executor.currentState())
            executor.confirmTakeoff()
            executor.tick(clock.nowMs())
            driveUntilTerminal(executor, clock)

            assertEquals(ExecutorState.DONE, executor.currentState())
            val photosAfter = journal.events.filter { it.type == RunEventType.PHOTO_TAKEN }.mapNotNull { it.pointIndex }
            assertEquals(listOf(0, 1, 2, 3, 4), photosAfter)
            assertEquals(photosAfter.distinct(), photosAfter)
        }

    @Test
    fun crashMidMissionResumesFromFirstUnconfirmedPoint() =
        runBlocking {
            val mission = syntheticMission(pointCount = 5, cols = 5, speedMs = 6.0)
            val firstJournal = RecordingJournal()
            val snapshotStore = InMemorySnapshotStore()
            val firstClock = TestClock()
            val firstSimulator =
                SimulatedDroneController(clock = firstClock, config = testSimulatorConfig())
            val firstExecutor =
                MissionExecutor(
                    mission = mission,
                    controller = firstSimulator,
                    localRunId = "run-crash",
                    journal = firstJournal,
                    snapshotStore = snapshotStore,
                )
            assertTrue(firstSimulator.connect().isSuccess)
            firstExecutor.start()
            firstExecutor.tick(firstClock.nowMs())
            firstExecutor.confirmTakeoff()
            firstExecutor.tick(firstClock.nowMs())

            driveUntil(firstExecutor, firstClock) {
                firstJournal.events.count { it.type == RunEventType.PHOTO_TAKEN } >= 2
            }
            val savedSnapshot = snapshotStore.load("run-crash")
            assertNotNull(savedSnapshot)
            assertEquals(2, savedSnapshot!!.nextPointIndex)
            assertEquals(1, savedSnapshot.lastConfirmedPointIndex)

            val secondJournal = RecordingJournal()
            val secondClock = TestClock()
            val secondSimulator =
                SimulatedDroneController(clock = secondClock, config = testSimulatorConfig())
            val restoredExecutor =
                MissionExecutor.restore(
                    mission = mission,
                    controller = secondSimulator,
                    snapshot = savedSnapshot,
                    journal = secondJournal,
                    snapshotStore = snapshotStore,
                )
            assertTrue(secondSimulator.connect().isSuccess)
            restoredExecutor.tick(secondClock.nowMs())
            assertEquals(ExecutorState.READY, restoredExecutor.currentState())
            restoredExecutor.confirmTakeoff()
            restoredExecutor.tick(secondClock.nowMs())
            driveUntilTerminal(restoredExecutor, secondClock)

            assertEquals(ExecutorState.DONE, restoredExecutor.currentState())
            val resumedPhotos =
                secondJournal.events
                    .filter { it.type == RunEventType.PHOTO_TAKEN }
                    .mapNotNull { it.pointIndex }
            assertEquals(listOf(2, 3, 4), resumedPhotos)
        }

    @Test
    fun pauseDuringMissionResumesWithoutSkippingOrDuplicatingPhotos() =
        runBlocking {
            val mission = syntheticMission(pointCount = 3, cols = 3, speedMs = 6.0)
            val journal = RecordingJournal()
            val clock = TestClock()
            val simulator = SimulatedDroneController(clock = clock, config = testSimulatorConfig())
            val executor = MissionExecutor(mission, simulator, "run-pause", journal)
            assertTrue(simulator.connect().isSuccess)
            executor.start()
            executor.tick(clock.nowMs())
            executor.confirmTakeoff()
            executor.tick(clock.nowMs())

            driveUntil(executor, clock) {
                journal.events.count { it.type == RunEventType.PHOTO_TAKEN } >= 1 &&
                    executor.currentState() == ExecutorState.GOTO_POINT
            }
            executor.pause()
            executor.tick(clock.nowMs())
            assertEquals(ExecutorState.PAUSED, executor.currentState())
            val photosAtPause = journal.events.count { it.type == RunEventType.PHOTO_TAKEN }
            repeat(5) {
                clock.advanceBy(100)
                executor.tick(clock.nowMs())
            }
            assertEquals(photosAtPause, journal.events.count { it.type == RunEventType.PHOTO_TAKEN })
            executor.resume()
            executor.tick(clock.nowMs())
            assertTrue(executor.currentState() != ExecutorState.PAUSED)
            driveUntilTerminal(executor, clock)
            assertEquals(ExecutorState.DONE, executor.currentState())
            val photos = journal.events.filter { it.type == RunEventType.PHOTO_TAKEN }.mapNotNull { it.pointIndex }
            assertEquals(listOf(0, 1, 2), photos)
        }

    @Test
    fun randomEventsKeepStateTransitionsValidAndTerminalAbsorbing() =
        runBlocking {
            val mission = syntheticMission(pointCount = 4, cols = 4, speedMs = 6.0)
            val journal = RecordingJournal()
            val clock = TestClock()
            val simulator = SimulatedDroneController(clock = clock, config = testSimulatorConfig())
            val executor = MissionExecutor(mission, simulator, "run-property", journal)
            assertTrue(simulator.connect().isSuccess)
            val random = Random(1234L)
            executor.start()
            executor.tick(clock.nowMs())
            repeat(400) {
                when (random.nextInt(8)) {
                    0 -> executor.pause()
                    1 -> executor.resume()
                    2 -> executor.returnToHome()
                    3 -> executor.safetyPause()
                    4 -> executor.safetyRth()
                    5 -> executor.confirmTakeoff()
                    6 -> executor.abort()
                    else -> executor.confirmBatterySwap()
                }
                clock.advanceBy(100)
                val before = executor.currentState()
                executor.tick(clock.nowMs())
                val after = executor.currentState()
                assertEquals(after, executor.stateFlow.value)
                if (ExecutorStateMachine.isTerminal(before)) {
                    assertEquals(before, after)
                }
            }
            executor.transitionHistory().forEach { transition ->
                assertTrue(
                    ExecutorStateMachine.canTransition(transition.from, transition.to),
                    "Tranziție invalidă în istoric: $transition",
                )
            }
        }

    private suspend fun driveUntilTerminal(
        executor: MissionExecutor,
        clock: TestClock,
        onTick: () -> Unit = {},
    ) {
        driveUntil(executor, clock, onTick = onTick) { executor.isTerminal() }
    }

    private suspend fun driveUntil(
        executor: MissionExecutor,
        clock: TestClock,
        maxTicks: Int = 200_000,
        onTick: () -> Unit = {},
        stopCondition: () -> Boolean,
    ) {
        var ticks = 0
        while (!stopCondition()) {
            check(ticks < maxTicks) {
                "Executorul nu a ajuns la starea dorită după $maxTicks tick-uri: ${executor.currentState()}"
            }
            clock.advanceBy(100)
            executor.tick(clock.nowMs())
            onTick()
            ticks += 1
        }
    }

    private fun testSimulatorConfig(photoLatencyMs: Long = 800L): SimulatorConfig =
        SimulatorConfig(
            homeLatitude = HOME_LAT,
            homeLongitude = HOME_LON,
            batteryDrainBasePctPerSecond = 0.0,
            batteryDrainPerMpsPctPerSecond = 0.0,
            lowBatteryThresholdPct = 0.0,
            photoLatencyMs = photoLatencyMs,
            minPhotoIntervalMs = 2_000L,
        )

    private fun syntheticMission(
        pointCount: Int,
        cols: Int = 20,
        speedMs: Double = 6.0,
        batterySplits: List<BatterySplit>? = null,
    ): MissionPlan {
        val rows = (pointCount + cols - 1) / cols
        val spacingM = 10.0
        val originNorthM = 20.0
        val originEastM = 20.0
        val points = mutableListOf<PhotoPoint>()
        val legs = mutableListOf<MissionLeg>()
        for (row in 0 until rows) {
            val rowStart = points.size
            val columns = if (row == rows - 1) pointCount - row * cols else cols
            for (colInRow in 0 until columns) {
                val col = if (row % 2 == 0) colInRow else cols - 1 - colInRow
                val index = row * cols + colInRow
                val north = originNorthM + row * spacingM
                val east = originEastM + col * spacingM
                val (lat, lon) = localToLatLon(north, east)
                points += PhotoPoint(index = index, lon = lon, lat = lat, leg = row)
            }
            legs +=
                MissionLeg(
                    index = row,
                    startPoint = rowStart,
                    endPoint = rowStart + columns - 1,
                )
        }
        val maxNorth = originNorthM + (rows - 1) * spacingM + 30.0
        val maxEast = originEastM + (cols - 1) * spacingM + 30.0
        val ring =
            listOf(
                localToLatLon(-20.0, -20.0).let { GeoPoint(lon = it.second, lat = it.first) },
                localToLatLon(-20.0, maxEast).let { GeoPoint(lon = it.second, lat = it.first) },
                localToLatLon(maxNorth, maxEast).let { GeoPoint(lon = it.second, lat = it.first) },
                localToLatLon(maxNorth, -20.0).let { GeoPoint(lon = it.second, lat = it.first) },
                localToLatLon(-20.0, -20.0).let { GeoPoint(lon = it.second, lat = it.first) },
            )
        return MissionPlan(
            formatVersion = 1,
            missionId = "mission-test-$pointCount",
            parcelId = "parcel-test",
            name = "Test $pointCount puncte",
            sha256 = "test",
            altitudeM = 50.0,
            speedMs = speedMs,
            gimbalPitchDeg = -90.0,
            captureMode = "hover",
            photoPoints = points,
            legs = legs,
            batterySplits = batterySplits ?: listOf(BatterySplit(1, 0, pointCount - 1)),
            geofence = GeoPolygon(listOf(ring)),
            limits =
                MissionLimits(
                    maxAltitudeM = 120.0,
                    maxDistanceM = 500.0,
                    minBatteryPctToContinue = 0.0,
                ),
            estimates =
                MissionEstimates(
                    durationMin = 1.0,
                    photos = pointCount,
                    batteries = batterySplits?.size ?: 1,
                ),
        )
    }

    private fun localToLatLon(
        northM: Double,
        eastM: Double,
    ): Pair<Double, Double> {
        val lat = HOME_LAT + northM / PositionController.METERS_PER_DEGREE_LATITUDE
        val lon =
            HOME_LON +
                eastM /
                (PositionController.METERS_PER_DEGREE_LATITUDE * cos(Math.toRadians(HOME_LAT)))
        return lat to lon
    }

    private fun horizontalDistanceMeters(
        lat1: Double,
        lon1: Double,
        lat2: Double,
        lon2: Double,
    ): Double {
        val north = (lat1 - lat2) * PositionController.METERS_PER_DEGREE_LATITUDE
        val east =
            (lon1 - lon2) *
                PositionController.METERS_PER_DEGREE_LATITUDE *
                cos(Math.toRadians((lat1 + lat2) / 2.0))
        return hypot(north, east)
    }

    private fun fixedSegmentDirection(
        mission: MissionPlan,
        point: PhotoPoint,
    ): Pair<Double, Double> {
        val previous = mission.photoPoints.firstOrNull { it.index == point.index - 1 }
        val previousLat = previous?.lat ?: HOME_LAT
        val previousLon = previous?.lon ?: HOME_LON
        val north = (point.lat - previousLat) * PositionController.METERS_PER_DEGREE_LATITUDE
        val east =
            (point.lon - previousLon) *
                PositionController.METERS_PER_DEGREE_LATITUDE *
                cos(Math.toRadians(HOME_LAT))
        val distance = hypot(north, east)
        return if (distance < 0.01) 0.0 to 0.0 else (north / distance) to (east / distance)
    }

    private fun inRectangleGeofence(
        lat: Double,
        lon: Double,
        geofence: GeoPolygon,
    ): Boolean {
        val ring = geofence.rings.first()
        val lats = ring.map { it.lat }
        val lons = ring.map { it.lon }
        return lat in lats.min()..lats.max() && lon in lons.min()..lons.max()
    }

    private class RecordingJournal : MissionRunJournal {
        val events = mutableListOf<JournalEvent>()

        override suspend fun record(event: JournalEvent) {
            events += event
        }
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

    private companion object {
        const val HOME_LAT = 44.55
        const val HOME_LON = 27.10
    }
}
