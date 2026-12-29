package ro.agridrone.core.data.api.generated.api

import ro.agridrone.core.data.api.generated.infrastructure.CollectionFormats.*
import retrofit2.http.*
import retrofit2.Response
import okhttp3.RequestBody
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

import ro.agridrone.core.data.api.generated.model.FarmCreate
import ro.agridrone.core.data.api.generated.model.FarmOut
import ro.agridrone.core.data.api.generated.model.FarmUpdate
import ro.agridrone.core.data.api.generated.model.HTTPValidationError
import ro.agridrone.core.data.api.generated.model.PageFarmOut

interface FarmsApi {
    /**
     * Create Farm
     * 
     * Responses:
     *  - 201: Successful Response
     *  - 422: Validation Error
     *
     * @param farmCreate 
     * @return [FarmOut]
     */
    @POST("api/v1/farms")
    suspend fun createFarmApiV1FarmsPost(@Body farmCreate: FarmCreate): Response<FarmOut>

    /**
     * Delete Farm
     * 
     * Responses:
     *  - 204: Successful Response
     *  - 422: Validation Error
     *
     * @param farmId 
     * @return [Unit]
     */
    @DELETE("api/v1/farms/{farm_id}")
    suspend fun deleteFarmApiV1FarmsFarmIdDelete(@Path("farm_id") farmId: java.util.UUID): Response<Unit>

    /**
     * Get Farm
     * 
     * Responses:
     *  - 200: Successful Response
     *  - 422: Validation Error
     *
     * @param farmId 
     * @return [FarmOut]
     */
    @GET("api/v1/farms/{farm_id}")
    suspend fun getFarmApiV1FarmsFarmIdGet(@Path("farm_id") farmId: java.util.UUID): Response<FarmOut>

    /**
     * List Farms
     * 
     * Responses:
     *  - 200: Successful Response
     *  - 422: Validation Error
     *
     * @param limit  (optional, default to 50)
     * @param offset  (optional, default to 0)
     * @return [PageFarmOut]
     */
    @GET("api/v1/farms")
    suspend fun listFarmsApiV1FarmsGet(@Query("limit") limit: kotlin.Int? = 50, @Query("offset") offset: kotlin.Int? = 0): Response<PageFarmOut>

    /**
     * Update Farm
     * 
     * Responses:
     *  - 200: Successful Response
     *  - 422: Validation Error
     *
     * @param farmId 
     * @param farmUpdate 
     * @return [FarmOut]
     */
    @PATCH("api/v1/farms/{farm_id}")
    suspend fun updateFarmApiV1FarmsFarmIdPatch(@Path("farm_id") farmId: java.util.UUID, @Body farmUpdate: FarmUpdate): Response<FarmOut>

}
