@file:Suppress("MagicNumber", "LongMethod")

package ro.agridrone.droneapp.flight

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import ro.agridrone.core.data.db.DroneDatabase
import ro.agridrone.core.data.db.MissionEntity
import ro.agridrone.core.data.repository.RunRepository
import ro.agridrone.core.mission.MissionHash
import ro.agridrone.drone.api.DroneController
import ro.agridrone.drone.dji.DjiMini2Controller
import ro.agridrone.drone.sim.SimulatedDroneController
import ro.agridrone.drone.sim.SimulatorConfig
import ro.agridrone.droneapp.di.DroneControllerProvider
import ro.agridrone.droneapp.di.SimulatorControllerFactory
import ro.agridrone.droneapp.settings.SimulatorSettingsStore
import java.time.Duration
import javax.inject.Provider

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class FlightViewModelIntegrationTest {
    private lateinit var database: DroneDatabase
    private lateinit var repository: RunRepository
    private lateinit var viewModel: FlightViewModel

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database =
            Room
                .inMemoryDatabaseBuilder(context, DroneDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        repository = RunRepository(database)
        val json = testMissionJson()
        runBlocking {
            repository.saveMission(
                MissionEntity(
                    id = MISSION_ID,
                    name = "D11 test mission",
                    json = json,
                    sha256 = MissionHash.computeForMissionJson(json).orEmpty(),
                    downloadedAt = 1_000L,
                ),
            )
        }
        val settingsStore = SimulatorSettingsStore(context).also { it.setEnabled(true) }
        val provider =
            DroneControllerProvider(
                djiProvider =
                    object : Provider<DjiMini2Controller> {
                        override fun get(): DjiMini2Controller = error("DJI nu se folosește în test")
                    },
                simulatorSettingsStore = settingsStore,
                simulatorFactory =
                    object : SimulatorControllerFactory {
                        override fun create(
                            homeLatitude: Double,
                            homeLongitude: Double,
                        ): DroneController =
                            SimulatedDroneController(
                                config =
                                    SimulatorConfig(
                                        homeLatitude = homeLatitude,
                                        homeLongitude = homeLongitude,
                                        photoLatencyMs = 0L,
                                        minPhotoIntervalMs = 0L,
                                        batteryDrainBasePctPerSecond = 0.0,
                                        batteryDrainPerMpsPctPerSecond = 0.0,
                                    ),
                            )
                    },
            )
        viewModel =
            FlightViewModel(
                context = context,
                savedStateHandle = SavedStateHandle(mapOf("missionId" to MISSION_ID)),
                runRepository = repository,
                database = database,
                controllerProvider = provider,
            )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun simulatedMissionCompletesAndProducesPhotos() {
        pumpUntil(10_000L) {
            val state = viewModel.state.value
            state.controllerConnected && state.preflightChecks.size == 9
        }
        viewModel.onAreaClearChange(true)
        viewModel.onVlosChange(true)
        viewModel.onWindChange(true)
        pumpUntil(2_000L) { viewModel.state.value.canStartMission }
        assertTrue("Butonul de start trebuie activ după checklist", viewModel.state.value.canStartMission)

        viewModel.startMission()
        pumpUntil(60_000L) { viewModel.state.value.stage == FlightStage.SUMMARY }
        val state = viewModel.state.value
        assertEquals(
            "Starea finală neașteptată: executor=${state.executorState}, " +
                "punct=${state.currentPointOrdinal}/${state.totalPoints}, " +
                "poze=${state.completedPointIndices}, ratate=${state.missedPointIndices}, " +
                "alerte=${state.alerts.map { it.title }}",
            FlightStage.SUMMARY,
            state.stage,
        )
        val summary = state.summary
        assertNotNull(summary)
        assertEquals(FlightOutcome.COMPLETED, summary!!.outcome)
        assertEquals(2, summary.photosTaken)
        assertEquals(0, summary.missedPoints)
        assertEquals(2, state.completedPointIndices.size)
    }

    private fun pumpUntil(
        timeoutMs: Long,
        condition: () -> Boolean,
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline && !condition()) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50L))
            Thread.sleep(50L)
        }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50L))
    }

    private fun testMissionJson(): String {
        val points =
            buildJsonArray {
                add(
                    buildJsonObject {
                        put("index", JsonPrimitive(0))
                        put("leg", JsonPrimitive(0))
                        put("lat", JsonPrimitive(44.55))
                        put("lon", JsonPrimitive(27.10))
                    },
                )
                add(
                    buildJsonObject {
                        put("index", JsonPrimitive(1))
                        put("leg", JsonPrimitive(0))
                        put("lat", JsonPrimitive(44.55003))
                        put("lon", JsonPrimitive(27.10003))
                    },
                )
            }
        val geofenceRing =
            JsonArray(
                listOf(
                    JsonArray(listOf(JsonPrimitive(27.098), JsonPrimitive(44.548))),
                    JsonArray(listOf(JsonPrimitive(27.102), JsonPrimitive(44.548))),
                    JsonArray(listOf(JsonPrimitive(27.102), JsonPrimitive(44.552))),
                    JsonArray(listOf(JsonPrimitive(27.098), JsonPrimitive(44.552))),
                    JsonArray(listOf(JsonPrimitive(27.098), JsonPrimitive(44.548))),
                ),
            )
        val unsigned =
            buildJsonObject {
                put("format_version", JsonPrimitive(1))
                put("mission_id", JsonPrimitive(MISSION_ID))
                put("parcel_id", JsonPrimitive("test-parcel"))
                put("name", JsonPrimitive("D11 test mission"))
                put("altitude_m", JsonPrimitive(2.0))
                put("speed_ms", JsonPrimitive(4.0))
                put("gimbal_pitch_deg", JsonPrimitive(-90.0))
                put("capture_mode", JsonPrimitive("hover"))
                put("photo_points", points)
                put(
                    "legs",
                    buildJsonArray {
                        add(
                            buildJsonObject {
                                put("index", JsonPrimitive(0))
                                put("start_point", JsonPrimitive(0))
                                put("end_point", JsonPrimitive(1))
                            },
                        )
                    },
                )
                put(
                    "battery_splits",
                    buildJsonArray {
                        add(
                            buildJsonObject {
                                put("battery", JsonPrimitive(1))
                                put("first_point", JsonPrimitive(0))
                                put("last_point", JsonPrimitive(1))
                            },
                        )
                    },
                )
                put(
                    "geofence",
                    buildJsonObject {
                        put("type", JsonPrimitive("Polygon"))
                        put("coordinates", JsonArray(listOf(geofenceRing)))
                    },
                )
                put(
                    "limits",
                    buildJsonObject {
                        put("max_altitude_m", JsonPrimitive(100.0))
                        put("max_distance_m", JsonPrimitive(500.0))
                        put("min_battery_pct_to_continue", JsonPrimitive(30.0))
                    },
                )
                put(
                    "estimates",
                    buildJsonObject {
                        put("duration_min", JsonPrimitive(1.0))
                        put("photos", JsonPrimitive(2))
                        put("batteries", JsonPrimitive(1))
                    },
                )
            }
        val hash = MissionHash.sha256OfUnsigned(unsigned)
        val signed = JsonObject(unsigned.toMutableMap().apply { put("sha256", JsonPrimitive(hash)) })
        return Json.encodeToString(JsonObject.serializer(), signed)
    }

    private companion object {
        const val MISSION_ID = "d11-test-mission"
    }
}
