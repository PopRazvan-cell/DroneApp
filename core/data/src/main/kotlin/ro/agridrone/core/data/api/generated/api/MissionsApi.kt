package ro.agridrone.core.data.api.generated.api

import ro.agridrone.core.data.api.generated.infrastructure.CollectionFormats.*
import retrofit2.http.*
import retrofit2.Response
import okhttp3.RequestBody
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

import ro.agridrone.core.data.api.generated.model.HTTPValidationError
import ro.agridrone.core.data.api.generated.model.MissionCreate
import ro.agridrone.core.data.api.generated.model.MissionDetailOut
import ro.agridrone.core.data.api.generated.model.MissionPlanPreviewOut
import ro.agridrone.core.data.api.generated.model.MissionPlanRequest
import ro.agridrone.core.data.api.generated.model.MissionRunCreate
import ro.agridrone.core.data.api.generated.model.MissionRunOut
import ro.agridrone.core.data.api.generated.model.MissionRunStartedOut
import ro.agridrone.core.data.api.generated.model.MissionRunUpdate
import ro.agridrone.core.data.api.generated.model.MissionUpdate
import ro.agridrone.core.data.api.generated.model.PageMissionOut
import ro.agridrone.core.data.api.generated.model.PageMissionRunOut
import ro.agridrone.core.data.api.generated.model.Payload
import ro.agridrone.core.data.api.generated.model.ResponseGetMissionApiV1MissionsMissionIdGet
import ro.agridrone.core.data.api.generated.model.RunEventsOut

interface MissionsApi {
    /**
     * Create Mission
     * Plan and persist a mission in &#x60;&#x60;draft&#x60;&#x60; status.
     * Responses:
     *  - 201: Successful Response
     *  - 422: Validation Error
     *
     * @param missionCreate 
     * @return [MissionDetailOut]
     */
    @POST("api/v1/missions")
    suspend fun createMissionApiV1MissionsPost(@Body missionCreate: MissionCreate): Response<MissionDetailOut>

    /**
     * Delete Mission
     * 
     * Responses:
     *  - 204: Successful Response
     *  - 422: Validation Error
     *
     * @param missionId 
     * @return [Unit]
     */
    @DELETE("api/v1/missions/{mission_id}")
    suspend fun deleteMissionApiV1MissionsMissionIdDelete(@Path("mission_id") missionId: java.util.UUID): Response<Unit>


    /**
    * enum for parameter format
    */
    enum class FormatExportMissionEndpointApiV1MissionsMissionIdExportGet(val value: kotlin.String) {
        @SerialName(value = "json") JSON("json"),
        @SerialName(value = "kml") KML("kml"),
        @SerialName(value = "litchi_csv") LITCHI_CSV("litchi_csv")
    }

    /**
     * Export Mission Endpoint
     * Download a mission as internal JSON, KML or Litchi CSV.
     * Responses:
     *  - 200: Successful Response
     *  - 422: Validation Error
     *
     * @param missionId 
     * @param format  (optional, default to json)
     * @return [kotlin.Any]
     */
    @GET("api/v1/missions/{mission_id}/export")
    suspend fun exportMissionEndpointApiV1MissionsMissionIdExportGet(@Path("mission_id") missionId: java.util.UUID, @Query("format") format: FormatExportMissionEndpointApiV1MissionsMissionIdExportGet? = FormatExportMissionEndpointApiV1MissionsMissionIdExportGet.JSON): Response<kotlin.Any>


    /**
    * enum for parameter format
    */
    enum class FormatGetMissionApiV1MissionsMissionIdGet(val value: kotlin.String) {
        @SerialName(value = "json") JSON("json")
    }

    /**
     * Get Mission
     * Return mission detail, or the exact DroneApp JSON with &#x60;&#x60;?format&#x3D;json&#x60;&#x60;.
     * Responses:
     *  - 200: Successful Response
     *  - 422: Validation Error
     *
     * @param missionId 
     * @param format  (optional)
     * @return [ResponseGetMissionApiV1MissionsMissionIdGet]
     */
    @GET("api/v1/missions/{mission_id}")
    suspend fun getMissionApiV1MissionsMissionIdGet(@Path("mission_id") missionId: java.util.UUID, @Query("format") format: FormatGetMissionApiV1MissionsMissionIdGet? = null): Response<ResponseGetMissionApiV1MissionsMissionIdGet>

    /**
     * Get Mission Run
     * 
     * Responses:
     *  - 200: Successful Response
     *  - 422: Validation Error
     *
     * @param runId 
     * @return [MissionRunOut]
     */
    @GET("api/v1/mission-runs/{run_id}")
    suspend fun getMissionRunApiV1MissionRunsRunIdGet(@Path("run_id") runId: java.util.UUID): Response<MissionRunOut>

    /**
     * List Mission Runs
     * List flight runs and progress for a mission (web detail view).
     * Responses:
     *  - 200: Successful Response
     *  - 422: Validation Error
     *
     * @param missionId 
     * @param limit  (optional, default to 50)
     * @param offset  (optional, default to 0)
     * @return [PageMissionRunOut]
     */
    @GET("api/v1/missions/{mission_id}/runs")
    suspend fun listMissionRunsApiV1MissionsMissionIdRunsGet(@Path("mission_id") missionId: java.util.UUID, @Query("limit") limit: kotlin.Int? = 50, @Query("offset") offset: kotlin.Int? = 0): Response<PageMissionRunOut>

    /**
     * List Missions
     * 
     * Responses:
     *  - 200: Successful Response
     *  - 422: Validation Error
     *
     * @param parcelId  (optional)
     * @param status  (optional)
     * @param limit  (optional, default to 50)
     * @param offset  (optional, default to 0)
     * @return [PageMissionOut]
     */
    @GET("api/v1/missions")
    suspend fun listMissionsApiV1MissionsGet(@Query("parcel_id") parcelId: java.util.UUID? = null, @Query("status") status: kotlin.String? = null, @Query("limit") limit: kotlin.Int? = 50, @Query("offset") offset: kotlin.Int? = 0): Response<PageMissionOut>

    /**
     * Patch Mission Run
     * Finish a run as completed/aborted/partial and update mission status.
     * Responses:
     *  - 200: Successful Response
     *  - 422: Validation Error
     *
     * @param runId 
     * @param missionRunUpdate 
     * @return [MissionRunOut]
     */
    @PATCH("api/v1/mission-runs/{run_id}")
    suspend fun patchMissionRunApiV1MissionRunsRunIdPatch(@Path("run_id") runId: java.util.UUID, @Body missionRunUpdate: MissionRunUpdate): Response<MissionRunOut>

    /**
     * Post Run Events
     * Append a batch of DroneApp outbox events idempotently by &#x60;&#x60;event_id&#x60;&#x60;.
     * Responses:
     *  - 200: Successful Response
     *  - 422: Validation Error
     *
     * @param runId 
     * @param payload 
     * @return [RunEventsOut]
     */
    @POST("api/v1/mission-runs/{run_id}/events")
    suspend fun postRunEventsApiV1MissionRunsRunIdEventsPost(@Path("run_id") runId: java.util.UUID, @Body payload: Payload): Response<RunEventsOut>

    /**
     * Preview Mission
     * Preview flight lines, photo points and estimates without saving.
     * Responses:
     *  - 200: Successful Response
     *  - 422: Validation Error
     *
     * @param missionPlanRequest 
     * @return [MissionPlanPreviewOut]
     */
    @POST("api/v1/missions/plan")
    suspend fun previewMissionApiV1MissionsPlanPost(@Body missionPlanRequest: MissionPlanRequest): Response<MissionPlanPreviewOut>

    /**
     * Start Mission Run
     * Start a DroneApp flight run and create/link its DroneAPI flight.
     * Responses:
     *  - 201: Successful Response
     *  - 422: Validation Error
     *
     * @param missionId 
     * @param missionRunCreate  (optional)
     * @return [MissionRunStartedOut]
     */
    @POST("api/v1/missions/{mission_id}/runs")
    suspend fun startMissionRunApiV1MissionsMissionIdRunsPost(@Path("mission_id") missionId: java.util.UUID, @Body missionRunCreate: MissionRunCreate? = null): Response<MissionRunStartedOut>

    /**
     * Update Mission
     * Rename a mission or mark it ready for DroneApp (draft -&gt; ready).
     * Responses:
     *  - 200: Successful Response
     *  - 422: Validation Error
     *
     * @param missionId 
     * @param missionUpdate 
     * @return [MissionDetailOut]
     */
    @PATCH("api/v1/missions/{mission_id}")
    suspend fun updateMissionApiV1MissionsMissionIdPatch(@Path("mission_id") missionId: java.util.UUID, @Body missionUpdate: MissionUpdate): Response<MissionDetailOut>

}
