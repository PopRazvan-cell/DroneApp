package ro.agridrone.core.data.api

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DroneApiClientTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        runCatching { server.shutdown() }
    }

    private fun client(token: String = "dev-token"): DroneApiClient =
        DroneApiClient(
            baseUrl = server.url("/").toString(),
            bearerToken = token,
        )

    @Test
    fun healthSendsBearerTokenAndParsesGeneratedResponse() {
        server.enqueue(
            jsonResponse(
                """
                {
                  "status": "ok",
                  "version": "0.0.1",
                  "db": "ok",
                  "redis": "ok",
                  "storage": "ok"
                }
                """.trimIndent(),
            ),
        )

        val health = runBlocking { client().health() }
        val request = server.takeRequest()

        assertEquals("0.0.1", health.version)
        assertEquals("/api/v1/healthz", request.path)
        assertEquals("Bearer dev-token", request.getHeader("Authorization"))
    }

    @Test
    fun readyMissionsRequestsReadyStatusAndParsesGeneratedPage() {
        server.enqueue(
            jsonResponse(
                """
                {
                  "items": [
                    {
                      "id": "11111111-1111-1111-1111-111111111111",
                      "parcel_id": "22222222-2222-2222-2222-222222222222",
                      "name": "Parcela Nord",
                      "status": "ready",
                      "altitude_m": 80.0,
                      "speed_ms": 6.0,
                      "gimbal_pitch_deg": -90.0,
                      "capture_mode": "hover",
                      "estimates": {
                        "duration_min": 18.5,
                        "photos": 120,
                        "batteries": 2
                      },
                      "gsd_cm": 2.15,
                      "sha256": "abc123",
                      "created_at": "2026-12-29T10:00:00Z",
                      "updated_at": "2026-12-29T10:05:00Z"
                    }
                  ],
                  "total": 1
                }
                """.trimIndent(),
            ),
        )

        val page = runBlocking { client().readyMissions(limit = 25, offset = 5) }
        val request = server.takeRequest()

        assertEquals(1, page.total)
        assertEquals("Parcela Nord", page.items.single().name)
        assertEquals("ready", page.items.single().status)
        assertTrue(request.path.orEmpty().startsWith("/api/v1/missions?"))
        assertEquals("ready", request.requestUrl?.queryParameter("status"))
        assertEquals("25", request.requestUrl?.queryParameter("limit"))
        assertEquals("5", request.requestUrl?.queryParameter("offset"))
        assertEquals("Bearer dev-token", request.getHeader("Authorization"))
    }

    @Test
    fun downloadMissionJsonReturnsRawBodyWithFormatAndAuth() {
        val body = """{"format_version":1,"sha256":"abc"}"""
        server.enqueue(jsonResponse(body))

        val raw = runBlocking { client().downloadMissionJson("mission-uuid") }
        val request = server.takeRequest()

        assertEquals(body, raw)
        assertEquals("/api/v1/missions/mission-uuid", request.requestUrl?.encodedPath)
        assertEquals("json", request.requestUrl?.queryParameter("format"))
        assertEquals("Bearer dev-token", request.getHeader("Authorization"))
    }

    @Test
    fun problemJson404BecomesApiErrorWithDetail() {
        server.enqueue(
            MockResponse()
                .setResponseCode(404)
                .setHeader("Content-Type", "application/problem+json")
                .setBody(
                    """
                    {
                      "type": "about:blank",
                      "title": "Not Found",
                      "status": 404,
                      "detail": "Misiunea nu există"
                    }
                    """.trimIndent(),
                ),
        )

        val error =
            assertThrows(ApiError::class.java) {
                runBlocking { client().readyMissions() }
            }

        assertEquals(404, error.status)
        assertEquals("Not Found", error.title)
        assertEquals("Misiunea nu există", error.detail)
    }

    @Test
    fun networkFailureBecomesNetworkError() {
        val unavailableUrl = server.url("/").toString()
        server.shutdown()

        val error =
            assertThrows(NetworkError::class.java) {
                runBlocking {
                    DroneApiClient(baseUrl = unavailableUrl, bearerToken = "dev-token").health()
                }
            }

        assertNotNull(error.cause)
    }

    private fun jsonResponse(body: String): MockResponse =
        MockResponse()
            .setResponseCode(200)
            .setHeader("Content-Type", "application/json")
            .setBody(body)
}
