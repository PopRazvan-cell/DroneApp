package ro.agridrone.core.data.api.generated.api

import ro.agridrone.core.data.api.generated.infrastructure.CollectionFormats.*
import retrofit2.http.*
import retrofit2.Response
import okhttp3.RequestBody
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

import ro.agridrone.core.data.api.generated.model.CaptureSummaryOut
import ro.agridrone.core.data.api.generated.model.HTTPValidationError
import ro.agridrone.core.data.api.generated.model.MediaOut
import ro.agridrone.core.data.api.generated.model.PageMediaOut
import ro.agridrone.core.data.api.generated.model.UploadSessionOut

interface MediaApi {
    /**
     * Create Upload Session
     * 
     * Responses:
     *  - 200: Successful Response
     *  - 422: Validation Error
     *
     * @param flightId 
     * @return [UploadSessionOut]
     */
    @POST("api/v1/flights/{flight_id}/upload-session")
    suspend fun createUploadSessionApiV1FlightsFlightIdUploadSessionPost(@Path("flight_id") flightId: java.util.UUID): Response<UploadSessionOut>

    /**
     * Get Capture Summary
     * 
     * Responses:
     *  - 200: Successful Response
     *  - 422: Validation Error
     *
     * @param flightId 
     * @return [CaptureSummaryOut]
     */
    @GET("api/v1/flights/{flight_id}/capture-summary")
    suspend fun getCaptureSummaryApiV1FlightsFlightIdCaptureSummaryGet(@Path("flight_id") flightId: java.util.UUID): Response<CaptureSummaryOut>

    /**
     * Get Media
     * 
     * Responses:
     *  - 200: Successful Response
     *  - 422: Validation Error
     *
     * @param mediaId 
     * @return [MediaOut]
     */
    @GET("api/v1/media/{media_id}")
    suspend fun getMediaApiV1MediaMediaIdGet(@Path("media_id") mediaId: java.util.UUID): Response<MediaOut>

    /**
     * List Media
     * 
     * Responses:
     *  - 200: Successful Response
     *  - 422: Validation Error
     *
     * @param flightId 
     * @param type  (optional)
     * @param bbox  (optional)
     * @param limit  (optional, default to 50)
     * @param offset  (optional, default to 0)
     * @return [PageMediaOut]
     */
    @GET("api/v1/flights/{flight_id}/media")
    suspend fun listMediaApiV1FlightsFlightIdMediaGet(@Path("flight_id") flightId: java.util.UUID, @Query("type") type: kotlin.String? = null, @Query("bbox") bbox: kotlin.String? = null, @Query("limit") limit: kotlin.Int? = 50, @Query("offset") offset: kotlin.Int? = 0): Response<PageMediaOut>

    /**
     * Serve Media File
     * 
     * Responses:
     *  - 200: Successful Response
     *  - 422: Validation Error
     *
     * @param mediaId 
     * @param exp 
     * @param sig 
     * @return [kotlin.Any]
     */
    @GET("api/v1/files/media/{media_id}")
    suspend fun serveMediaFileApiV1FilesMediaMediaIdGet(@Path("media_id") mediaId: java.util.UUID, @Query("exp") exp: kotlin.Int, @Query("sig") sig: kotlin.String): Response<kotlin.Any>

    /**
     * Serve Media Thumbnail
     * 
     * Responses:
     *  - 200: Successful Response
     *  - 422: Validation Error
     *
     * @param mediaId 
     * @param exp 
     * @param sig 
     * @return [kotlin.Any]
     */
    @GET("api/v1/files/media/{media_id}/thumbnail")
    suspend fun serveMediaThumbnailApiV1FilesMediaMediaIdThumbnailGet(@Path("media_id") mediaId: java.util.UUID, @Query("exp") exp: kotlin.Int, @Query("sig") sig: kotlin.String): Response<kotlin.Any>

    /**
     * Serve Signed File
     * 
     * Responses:
     *  - 200: Successful Response
     *  - 422: Validation Error
     *
     * @param key 
     * @param exp 
     * @param sig 
     * @return [kotlin.Any]
     */
    @GET("api/v1/files/{key}")
    suspend fun serveSignedFileApiV1FilesKeyGet(@Path("key") key: kotlin.String, @Query("exp") exp: kotlin.Int, @Query("sig") sig: kotlin.String): Response<kotlin.Any>

}
