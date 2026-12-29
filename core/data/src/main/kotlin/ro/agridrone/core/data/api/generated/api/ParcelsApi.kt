package ro.agridrone.core.data.api.generated.api

import ro.agridrone.core.data.api.generated.infrastructure.CollectionFormats.*
import retrofit2.http.*
import retrofit2.Response
import okhttp3.RequestBody
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

import ro.agridrone.core.data.api.generated.model.CropCreate
import ro.agridrone.core.data.api.generated.model.CropOut
import ro.agridrone.core.data.api.generated.model.HTTPValidationError
import ro.agridrone.core.data.api.generated.model.ImportResult
import ro.agridrone.core.data.api.generated.model.PageParcelOut
import ro.agridrone.core.data.api.generated.model.ParcelCreate
import ro.agridrone.core.data.api.generated.model.ParcelOut
import ro.agridrone.core.data.api.generated.model.ParcelUpdate

interface ParcelsApi {
    /**
     * Create Crop
     * 
     * Responses:
     *  - 201: Successful Response
     *  - 422: Validation Error
     *
     * @param parcelId 
     * @param cropCreate 
     * @return [CropOut]
     */
    @POST("api/v1/parcels/{parcel_id}/crops")
    suspend fun createCropApiV1ParcelsParcelIdCropsPost(@Path("parcel_id") parcelId: java.util.UUID, @Body cropCreate: CropCreate): Response<CropOut>

    /**
     * Create Parcel
     * 
     * Responses:
     *  - 201: Successful Response
     *  - 422: Validation Error
     *
     * @param parcelCreate 
     * @return [ParcelOut]
     */
    @POST("api/v1/parcels")
    suspend fun createParcelApiV1ParcelsPost(@Body parcelCreate: ParcelCreate): Response<ParcelOut>

    /**
     * Delete Parcel
     * 
     * Responses:
     *  - 204: Successful Response
     *  - 422: Validation Error
     *
     * @param parcelId 
     * @return [Unit]
     */
    @DELETE("api/v1/parcels/{parcel_id}")
    suspend fun deleteParcelApiV1ParcelsParcelIdDelete(@Path("parcel_id") parcelId: java.util.UUID): Response<Unit>

    /**
     * Get Parcel
     * 
     * Responses:
     *  - 200: Successful Response
     *  - 422: Validation Error
     *
     * @param parcelId 
     * @return [ParcelOut]
     */
    @GET("api/v1/parcels/{parcel_id}")
    suspend fun getParcelApiV1ParcelsParcelIdGet(@Path("parcel_id") parcelId: java.util.UUID): Response<ParcelOut>

    /**
     * Import Parcels
     * 
     * Responses:
     *  - 200: Successful Response
     *  - 422: Validation Error
     *
     * @param farmId 
     * @param file 
     * @param commit  (optional, default to false)
     * @return [ImportResult]
     */
    @Multipart
    @POST("api/v1/parcels/import")
    suspend fun importParcelsApiV1ParcelsImportPost(@Part("farm_id") farmId: java.util.UUID, @Part("file") file: kotlin.String, @Part("commit") commit: kotlin.Boolean? = false): Response<ImportResult>

    /**
     * List Crops
     * 
     * Responses:
     *  - 200: Successful Response
     *  - 422: Validation Error
     *
     * @param parcelId 
     * @return [kotlin.collections.List<CropOut>]
     */
    @GET("api/v1/parcels/{parcel_id}/crops")
    suspend fun listCropsApiV1ParcelsParcelIdCropsGet(@Path("parcel_id") parcelId: java.util.UUID): Response<kotlin.collections.List<CropOut>>

    /**
     * List Parcels
     * 
     * Responses:
     *  - 200: Successful Response
     *  - 422: Validation Error
     *
     * @param farmId  (optional)
     * @param bbox  (optional)
     * @param limit  (optional, default to 50)
     * @param offset  (optional, default to 0)
     * @return [PageParcelOut]
     */
    @GET("api/v1/parcels")
    suspend fun listParcelsApiV1ParcelsGet(@Query("farm_id") farmId: java.util.UUID? = null, @Query("bbox") bbox: kotlin.String? = null, @Query("limit") limit: kotlin.Int? = 50, @Query("offset") offset: kotlin.Int? = 0): Response<PageParcelOut>

    /**
     * Update Parcel
     * 
     * Responses:
     *  - 200: Successful Response
     *  - 422: Validation Error
     *
     * @param parcelId 
     * @param parcelUpdate 
     * @return [ParcelOut]
     */
    @PATCH("api/v1/parcels/{parcel_id}")
    suspend fun updateParcelApiV1ParcelsParcelIdPatch(@Path("parcel_id") parcelId: java.util.UUID, @Body parcelUpdate: ParcelUpdate): Response<ParcelOut>

}
