@file:Suppress("MagicNumber", "LongMethod", "LargeClass", "TooManyFunctions")

package ro.agridrone.core.data.sync

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ro.agridrone.core.data.api.ApiError
import ro.agridrone.core.data.api.DroneApiClientFactory
import ro.agridrone.core.data.api.NetworkError
import ro.agridrone.core.data.db.DroneDatabase
import ro.agridrone.core.data.db.MissionEntity
import ro.agridrone.core.data.repository.NewRunEvent
import ro.agridrone.core.data.repository.RunRepository
import ro.agridrone.core.model.MissionRunStatus
import ro.agridrone.core.model.RunEventType
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RunSyncEngineTest {
    private lateinit var database: DroneDatabase
    private lateinit var repository: RunRepository
    private lateinit var server: MockWebServer
    private lateinit var backend: FakeBackend
    private val missionId = "11111111-1111-1111-1111-111111111111"
    private val serverRunId = UUID.randomUUID().toString()
    private val flightId = UUID.randomUUID().toString()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database =
            Room
                .inMemoryDatabaseBuilder(context, DroneDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        repository = RunRepository(database)
        backend = FakeBackend(serverRunId, flightId)
        server = MockWebServer()
        server.dispatcher = backend
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
        database.close()
    }

    private fun engine(
        nowMillis: Long = 10_000L,
        baseUrl: String = server.url("/").toString(),
    ): RunSyncEngine =
        RunSyncEngine(
            database = database,
            clientFactory = DroneApiClientFactory(),
            baseUrl = baseUrl,
            bearerToken = "dev-token",
            nowMillis = { nowMillis },
        )

    private suspend fun createRunWithEvents(
        count: Int,
        eventType: RunEventType = RunEventType.PHOTO_TAKEN,
    ): String {
        repository.saveMission(
            MissionEntity(
                id = missionId,
                name = "Misiune test",
                json = """{"format_version":1}""",
                sha256 = "hash",
                downloadedAt = 0L,
            ),
        )
        val localRunId = repository.createRun(missionId, startedAt = 1_000L)
        repository.appendEvents(
            localRunId = localRunId,
            events =
                List(count) { index ->
                    NewRunEvent(
                        type = eventType,
                        timestamp = 2_000L + index,
                        pointIndex = if (eventType == RunEventType.PHOTO_TAKEN) index else null,
                        filename = if (eventType == RunEventType.PHOTO_TAKEN) "DJI_$index.JPG" else null,
                    )
                },
        )
        return localRunId
    }

    @Test
    fun serverDownLeavesNothingSentThenRecoverySendsEverythingOnce() =
        runBlocking {
            val localRunId = createRunWithEvents(3, RunEventType.TAKEOFF)

            assertThrows(NetworkError::class.java) {
                runBlocking {
                    engine(baseUrl = "http://127.0.0.1:1/").syncAll()
                }
            }

            val untouched = repository.observeOutbox(localRunId).first()
            assertEquals(3, untouched.size)
            assertTrue(untouched.all { it.sentAt == null })
            assertNull(database.missionRunDao().getById(localRunId)?.serverRunId)
            assertTrue(backend.acceptedEventIds.isEmpty())

            engine(nowMillis = 20_000L).syncAll()

            val sent = repository.observeOutbox(localRunId).first()
            assertTrue(sent.all { it.sentAt == 20_000L })
            assertEquals(1, backend.startRunCalls)
            assertEquals(listOf(3), backend.batchSizes)
            assertEquals(3, backend.acceptedEventIds.size)
            assertEquals(0, backend.duplicateEvents)
            assertEquals(serverRunId, database.missionRunDao().getById(localRunId)?.serverRunId)
        }

    @Test
    fun fiveThousandEventsAreSentInBatchesWithoutDuplicates() =
        runBlocking {
            val localRunId = createRunWithEvents(5_000)
            engine().syncAll()

            assertEquals(25, backend.batchSizes.size)
            assertTrue(backend.batchSizes.all { it <= 200 })
            assertEquals(5_000, backend.batchSizes.sum())
            assertEquals(5_000, backend.acceptedEventIds.size)
            assertEquals(0, backend.duplicateEvents)
            assertEquals(0, database.runEventOutboxDao().countAllUnsent())
            assertTrue(
                repository.observeOutbox(localRunId).first().all { it.sentAt != null },
            )
        }

    @Test
    fun restartMidSyncKeepsEventsAndUsesServerIdempotency() =
        runBlocking {
            val localRunId = createRunWithEvents(450)
            repository.finishRun(
                localRunId = localRunId,
                status = MissionRunStatus.COMPLETED,
                lastPointIndex = 449,
                finishedAt = 9_000L,
            )
            backend.failEventsCallAfterAccept = 2

            assertThrows(ApiError::class.java) {
                runBlocking { engine(nowMillis = 20_000L).syncAll() }
            }

            assertEquals(200, repository.observeOutbox(localRunId).first().count { it.sentAt != null })
            assertEquals(250, database.runEventOutboxDao().countUnsent(localRunId))
            assertEquals(400, backend.acceptedEventIds.size)
            assertEquals(0, backend.patchCalls)

            // Simulăm repornirea aplicației: engine nou, aceeași bază Room și același server.
            backend.failEventsCallAfterAccept = null
            engine(nowMillis = 30_000L).syncAll()

            assertEquals(0, database.runEventOutboxDao().countUnsent(localRunId))
            assertEquals(450, backend.acceptedEventIds.size)
            assertEquals(200, backend.duplicateEvents)
            assertEquals(listOf(200, 200, 200, 50), backend.batchSizes)
            assertEquals(1, backend.patchCalls)
            assertEquals("completed", backend.patchedStatus)
            assertEquals(449, backend.patchedLastPoint)
            val run = database.missionRunDao().getById(localRunId)
            assertEquals(30_000L, run?.finalSyncedAt)
            assertNotNull(database.missionDao().getById(missionId)?.flownSyncedAt)
        }

    private class FakeBackend(
        private val serverRunId: String,
        private val flightId: String,
    ) : Dispatcher() {
        @Volatile
        var failEventsCallAfterAccept: Int? = null

        var startRunCalls: Int = 0
        var eventsCalls: Int = 0
        var patchCalls: Int = 0
        var duplicateEvents: Int = 0
        var patchedStatus: String? = null
        var patchedLastPoint: Int? = null
        val batchSizes = mutableListOf<Int>()
        val acceptedEventIds = LinkedHashSet<String>()
        private var missionId: String? = null

        override fun dispatch(request: RecordedRequest): MockResponse {
            val path = request.path.orEmpty()
            return when {
                request.method == "POST" && path.matches(Regex("/api/v1/missions/[^/]+/runs")) -> {
                    startRunCalls++
                    missionId = path.split("/")[4]
                    jsonResponse(
                        201,
                        """{"run_id":"$serverRunId","mission_id":"$missionId","flight_id":"$flightId"}""",
                    )
                }
                request.method == "POST" && path.endsWith("/events") -> handleEvents(request)
                request.method == "PATCH" && path.matches(Regex("/api/v1/mission-runs/[^/]+")) -> handlePatch(request)
                else -> MockResponse().setResponseCode(404)
            }
        }

        private fun handleEvents(request: RecordedRequest): MockResponse {
            eventsCalls++
            val payload = Json.parseToJsonElement(request.body.readUtf8()).jsonObject
            val ids =
                payload["events"]?.jsonArray.orEmpty().map { event ->
                    event.jsonObject.getValue("event_id").jsonPrimitive.content
                }
            batchSizes += ids.size
            var accepted = 0
            var duplicates = 0
            ids.forEach { id ->
                if (acceptedEventIds.add(id)) accepted++ else duplicates++
            }
            duplicateEvents += duplicates
            if (failEventsCallAfterAccept == eventsCalls) {
                return MockResponse()
                    .setResponseCode(503)
                    .setHeader("Content-Type", "application/problem+json")
                    .setBody("""{"title":"Service Unavailable","status":503,"detail":"temporary"}""")
            }
            return jsonResponse(
                200,
                """{"accepted":$accepted,"duplicates":$duplicates,"total":${ids.size}}""",
            )
        }

        private fun handlePatch(request: RecordedRequest): MockResponse {
            patchCalls++
            val payload = Json.parseToJsonElement(request.body.readUtf8()).jsonObject
            patchedStatus = payload["status"]?.jsonPrimitive?.content
            patchedLastPoint = payload["last_point_index"]?.jsonPrimitive?.intOrNull
            val lastPoint = patchedLastPoint?.toString() ?: "null"
            return jsonResponse(
                200,
                """
                {
                  "id": "$serverRunId",
                  "mission_id": "${missionId.orEmpty()}",
                  "flight_id": "$flightId",
                  "pilot": null,
                  "status": "$patchedStatus",
                  "started_at": "2026-01-01T00:00:00Z",
                  "ended_at": "2026-01-01T00:10:00Z",
                  "last_point_index": $lastPoint,
                  "photos_taken": 1,
                  "events_count": 1
                }
                """.trimIndent(),
            )
        }

        private fun jsonResponse(
            code: Int,
            body: String,
        ): MockResponse =
            MockResponse()
                .setResponseCode(code)
                .setHeader("Content-Type", "application/json")
                .setBody(body)
    }
}
