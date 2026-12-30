package ro.agridrone.core.data.executor

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ro.agridrone.core.data.db.DroneDatabase
import ro.agridrone.core.data.db.MissionEntity
import ro.agridrone.core.data.repository.RunRepository
import ro.agridrone.core.mission.executor.ExecutorSnapshot
import ro.agridrone.core.mission.executor.ExecutorState
import ro.agridrone.core.mission.executor.JournalEvent
import ro.agridrone.core.model.RunEventType
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExecutorStoreTest {
    private lateinit var database: DroneDatabase
    private lateinit var repository: RunRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database =
            Room
                .inMemoryDatabaseBuilder(context, DroneDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        repository = RunRepository(database)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun snapshotIsSavedLoadedAndFoundForMission() =
        runBlocking {
            val store = RoomExecutorSnapshotStore(database)
            val snapshot =
                ExecutorSnapshot(
                    missionId = "mission-snap",
                    localRunId = "run-snap",
                    state = ExecutorState.GOTO_POINT,
                    nextPointIndex = 12,
                    lastConfirmedPointIndex = 11,
                    missedPointIndices = listOf(4),
                    resumePointIndex = 12,
                    updatedAtMs = 5_000L,
                )
            repository.saveMission(mission("mission-snap"))
            val runId = repository.createRun("mission-snap", startedAt = 1_000L)
            val saved = snapshot.copy(localRunId = runId)

            store.save(saved)

            assertEquals(saved, store.load(runId))
            assertEquals(saved, store.findForMission("mission-snap"))
            assertNotNull(store.load(runId))
        }

    @Test
    fun journalWritesEventsToOutboxWithUuidV7AndDetails() =
        runBlocking {
            repository.saveMission(mission("mission-journal"))
            val runId = repository.createRun("mission-journal", startedAt = 1_000L)
            val journal = RunRepositoryMissionJournal(repository, runId)

            journal.record(
                JournalEvent(
                    type = RunEventType.RUN_STARTED,
                    timestampMs = 1_000L,
                    details = mapOf("mission_id" to "mission-journal"),
                ),
            )
            journal.record(
                JournalEvent(
                    type = RunEventType.PHOTO_TAKEN,
                    timestampMs = 2_000L,
                    pointIndex = 3,
                    filename = "DJI_0001.JPG",
                    details = mapOf("latitude" to "44.55", "longitude" to "27.10"),
                ),
            )

            val events = repository.observeOutbox(runId).first()
            assertEquals(listOf(RunEventType.RUN_STARTED.wire, RunEventType.PHOTO_TAKEN.wire), events.map { it.type })
            assertTrue(events.all { UUID.fromString(it.eventId).version() == 7 })
            assertEquals("DJI_0001.JPG", events[1].filename)
            assertEquals(3, events[1].pointIndex)
            assertTrue(events[1].detailsJson.orEmpty().contains("44.55"))
        }

    private fun mission(missionId: String): MissionEntity =
        MissionEntity(
            id = missionId,
            name = "Test",
            json = "{}",
            sha256 = "test",
            downloadedAt = 1L,
        )
}
