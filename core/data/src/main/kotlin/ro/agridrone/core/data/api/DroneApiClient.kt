package ro.agridrone.core.data.api

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query
import ro.agridrone.core.data.api.generated.api.MetaApi
import ro.agridrone.core.data.api.generated.api.MissionsApi
import ro.agridrone.core.data.api.generated.infrastructure.ApiClient
import ro.agridrone.core.data.api.generated.model.HealthResponse
import ro.agridrone.core.data.api.generated.model.MissionRunCreate
import ro.agridrone.core.data.api.generated.model.MissionRunOut
import ro.agridrone.core.data.api.generated.model.MissionRunStartedOut
import ro.agridrone.core.data.api.generated.model.MissionRunUpdate
import ro.agridrone.core.data.api.generated.model.PageMissionOut
import ro.agridrone.core.data.api.generated.model.Payload
import ro.agridrone.core.data.api.generated.model.RunEventIn
import ro.agridrone.core.data.api.generated.model.RunEventsOut
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

class DroneApiClient(
    baseUrl: String,
    bearerToken: String,
    httpClientBuilder: OkHttpClient.Builder = defaultHttpClientBuilder(),
) {
    private val normalizedBaseUrl = normalizeBaseUrl(baseUrl)
    private val apiClient =
        ApiClient(
            baseUrl = normalizedBaseUrl,
            okHttpClientBuilder = httpClientBuilder,
            authName = AUTH_NAME,
            bearerToken = bearerToken,
        )
    private val metaApi = apiClient.createService(MetaApi::class.java)
    private val missionsApi = apiClient.createService(MissionsApi::class.java)
    private val rawMissionsApi =
        Retrofit
            .Builder()
            .baseUrl(normalizedBaseUrl)
            .client(rawHttpClient(bearerToken))
            .build()
            .create(MissionRawApi::class.java)

    suspend fun health(): HealthResponse = execute { metaApi.healthzApiV1HealthzGet() }

    suspend fun readyMissions(
        limit: Int = 50,
        offset: Int = 0,
    ): PageMissionOut =
        execute {
            missionsApi.listMissionsApiV1MissionsGet(
                status = READY_STATUS,
                limit = limit,
                offset = offset,
            )
        }

    suspend fun downloadMissionJson(missionId: String): String {
        val response = callOrNetworkError { rawMissionsApi.getMissionJson(missionId, FORMAT_JSON) }
        if (!response.isSuccessful) {
            throw response.toApiError()
        }
        return response.body()?.string()
            ?: throw ApiError(response.code(), "Răspuns gol", "Serverul a trimis o misiune fără conținut.")
    }

    suspend fun startMissionRun(
        missionId: String,
        pilot: String? = null,
    ): MissionRunStartedOut =
        execute {
            missionsApi.startMissionRunApiV1MissionsMissionIdRunsPost(
                missionId = UUID.fromString(missionId),
                missionRunCreate = MissionRunCreate(pilot = pilot),
            )
        }

    suspend fun sendRunEvents(
        serverRunId: String,
        events: List<RunEventIn>,
    ): RunEventsOut =
        execute {
            missionsApi.postRunEventsApiV1MissionRunsRunIdEventsPost(
                runId = UUID.fromString(serverRunId),
                payload = Payload(events = events),
            )
        }

    suspend fun finishMissionRun(
        serverRunId: String,
        status: MissionRunUpdate.Status,
        lastPointIndex: Int? = null,
    ): MissionRunOut =
        execute {
            missionsApi.patchMissionRunApiV1MissionRunsRunIdPatch(
                runId = UUID.fromString(serverRunId),
                missionRunUpdate =
                    MissionRunUpdate(
                        status = status,
                        lastPointIndex = lastPointIndex,
                    ),
            )
        }

    private suspend fun <T> execute(call: suspend () -> Response<T>): T {
        val response = callOrNetworkError(call)
        if (!response.isSuccessful) {
            throw response.toApiError()
        }
        return response.body()
            ?: throw ApiError(response.code(), "Răspuns gol", "Serverul a răspuns fără conținut.")
    }

    private suspend fun <T> callOrNetworkError(call: suspend () -> Response<T>): Response<T> =
        try {
            call()
        } catch (error: IOException) {
            throw NetworkError(error)
        }

    private fun <T> Response<T>.toApiError(): ApiError {
        val rawBody = errorBody()?.string()
        val problem = parseProblem(rawBody)
        val fallbackTitle = message().ifBlank { "HTTP ${code()}" }
        return ApiError(
            status = code(),
            title = problem?.first ?: fallbackTitle,
            detail = problem?.second ?: rawBody?.takeIf { it.isNotBlank() } ?: fallbackTitle,
        )
    }

    companion object {
        private const val AUTH_NAME = "DevToken"
        private const val READY_STATUS = "ready"
        private const val FORMAT_JSON = "json"
    }
}

internal interface MissionRawApi {
    @GET("api/v1/missions/{mission_id}")
    suspend fun getMissionJson(
        @Path("mission_id") missionId: String,
        @Query("format") format: String,
    ): Response<ResponseBody>
}

private fun parseProblem(rawBody: String?): Pair<String, String>? {
    val json =
        rawBody
            ?.takeIf { it.isNotBlank() }
            ?.let { runCatching { Json.parseToJsonElement(it) }.getOrNull() }
            as? JsonObject
            ?: return null
    val title = json["title"].asText()
    val detail = json["detail"].asText()
    return when {
        title != null || detail != null -> (title ?: "Eroare API") to (detail ?: "")
        else -> null
    }
}

private fun JsonElement?.asText(): String? =
    when (this) {
        null, is JsonNull -> null
        is JsonPrimitive -> content
        else -> toString()
    }

private fun normalizeBaseUrl(raw: String): String {
    val trimmed = raw.trim()
    require(trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
        "URL-ul API trebuie să înceapă cu http:// sau https://"
    }
    return if (trimmed.endsWith("/")) trimmed else "$trimmed/"
}

class DroneApiClientFactory {
    fun create(
        baseUrl: String,
        bearerToken: String,
    ): DroneApiClient = DroneApiClient(baseUrl, bearerToken, defaultHttpClientBuilder())
}

private const val CONNECT_TIMEOUT_SECONDS = 10L
private const val READ_TIMEOUT_SECONDS = 20L
private const val WRITE_TIMEOUT_SECONDS = 20L

private fun defaultHttpClientBuilder(): OkHttpClient.Builder =
    OkHttpClient.Builder()
        .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .writeTimeout(WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)

private fun rawHttpClient(bearerToken: String): OkHttpClient =
    defaultHttpClientBuilder()
        .addInterceptor { chain ->
            val request =
                if (bearerToken.isBlank()) {
                    chain.request()
                } else {
                    chain
                        .request()
                        .newBuilder()
                        .header("Authorization", "Bearer $bearerToken")
                        .build()
                }
            chain.proceed(request)
        }.build()
