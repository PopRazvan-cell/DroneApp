package ro.agridrone.core.data.api.generated.api

import ro.agridrone.core.data.api.generated.infrastructure.CollectionFormats.*
import retrofit2.http.*
import retrofit2.Response
import okhttp3.RequestBody
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

import ro.agridrone.core.data.api.generated.model.HTTPValidationError

interface InternalApi {
    /**
     * Tus Hooks
     * 
     * Responses:
     *  - 200: Successful Response
     *  - 422: Validation Error
     *
     * @param requestBody 
     * @return [kotlin.Any]
     */
    @POST("internal/tus-hooks")
    suspend fun tusHooksInternalTusHooksPost(@Body requestBody: kotlin.collections.Map<kotlin.String, kotlin.Any>): Response<kotlin.Any>

}
