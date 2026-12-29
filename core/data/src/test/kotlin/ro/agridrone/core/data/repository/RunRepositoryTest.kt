@file:Suppress("MagicNumber", "LongMethod")

package ro.agridrone.core.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ro.agridrone.core.data.db.DroneDatabase
import ro.agridrone.core.data.db.MissionEntity
import ro.agridrone.core.model.MissionRunStatus
import ro.agridrone.core.model.RunEventType
import java.util.UUID
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RunRepositoryTest {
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
    fun eventsWrittenDuringFlightAppearInOutboxInOrder() =
        runBlocking {
            repository.saveMission(mission("mission-1"))
            val runId = repository.createRun("mission-1", startedAt = 1_000L)

            repository.appendEvent(runId, RunEventType.RUN_STARTED, timestamp = 2_000L)
            repository.appendEvent(runId, RunEventType.TAKEOFF, timestamp = 2_000L)
            repository.appendEvent(
                localRunId = runId,
                type = RunEventType.PHOTO_TAKEN,
                timestamp = 2_000L,
                pointIndex = 0,
                filename = "DJI_0001.JPG",
            )
            repository.appendEvent(runId, RunEventType.RUN_FINISHED, timestamp = 3_000L)

            val events = repository.observeOutbox(runId).first()

            assertEquals(
                listOf(
                    RunEventType.RUN_STARTED.wire,
                    RunEventType.TAKEOFF.wire,
                    RunEventType.PHOTO_TAKEN.wire,
                    RunEventType.RUN_FINISHED.wire,
                ),
                events.map { it.type },
            )
            assertTrue(events.all { it.sentAt == null })
            assertTrue(events.all { UUID.fromString(it.eventId).version() == 7 })
            val run = database.missionRunDao().getById(runId)
            assertEquals(0, run?.lastPointIndex)
        }

    @Test
    fun appendEventsAndFinishKeepLatestPointAndFinalStatus() =
        runBlocking {
            repository.saveMission(mission("mission-2"))
            val runId = repository.createRun("mission-2", startedAt = 100L)

            repository.appendEvents(
                localRunId = runId,
                events =
                    listOf(
                        NewRunEvent(type = RunEventType.TAKEOFF, timestamp = 200L),
                        NewRunEvent(type = RunEventType.PHOTO_TAKEN, timestamp = 300L, pointIndex = 2),
                        NewRunEvent(type = RunEventType.PHOTO_TAKEN, timestamp = 400L, pointIndex = 5),
                        NewRunEvent(type = RunEventType.PHOTO_TAKEN, timestamp = 500L, pointIndex = 3),
                    ),
            )
            repository.finishRun(
                localRunId = runId,
                status = MissionRunStatus.COMPLETED,
                lastPointIndex = 5,
                finishedAt = 600L,
            )

            val run = database.missionRunDao().getById(runId)
            assertNotNull(run)
            assertEquals(MissionRunStatus.COMPLETED.wire, run?.status)
            assertEquals(5, run?.lastPointIndex)
            assertEquals(600L, run?.finishedAt)
            assertNull(run?.finalSyncedAt)
        }

    @Test
    fun purgeExpiredKeepsRecentDataAndDeletesOldSyncedData() =
        runBlocking {
            val now = TimeUnit.DAYS.toMillis(200)
            val oldTime = now - TimeUnit.DAYS.toMillis(91)
            repository.saveMission(mission("old-mission"))
            repository.saveMission(mission("recent-mission"))

            val oldRunId = repository.createRun("old-mission", startedAt = oldTime)
            repository.appendEvent(oldRunId, RunEventType.TAKEOFF, timestamp = oldTime)
            repository.finishRun(oldRunId, MissionRunStatus.COMPLETED, lastPointIndex = 0, finishedAt = oldTime)
            database.missionRunDao().markFinalSynced(oldRunId, oldTime)
            database.missionDao().markFlownSynced("old-mission", oldTime)

            val recentRunId = repository.createRun("recent-mission", startedAt = now)
            repository.appendEvent(recentRunId, RunEventType.TAKEOFF, timestamp = now)
            repository.finishRun(recentRunId, MissionRunStatus.COMPLETED, lastPointIndex = 0, finishedAt = now)
            database.missionRunDao().markFinalSynced(recentRunId, now)
            database.missionDao().markFlownSynced("recent-mission", now)

            repository.purgeExpired(nowMillis = now)

            assertNull(database.missionDao().getById("old-mission"))
            assertNull(database.missionRunDao().getById(oldRunId))
            assertTrue(database.runEventOutboxDao().observeForRun(oldRunId).first().isEmpty())
            assertNotNull(database.missionDao().getById("recent-mission"))
            assertNotNull(database.missionRunDao().getById(recentRunId))
        }

    private fun mission(id: String): MissionEntity =
        MissionEntity(
            id = id,
            name = "Misiune $id",
            json = """{"format_version":1}""",
            sha256 = "hash-$id",
            downloadedAt = 1_000L,
        )
}
