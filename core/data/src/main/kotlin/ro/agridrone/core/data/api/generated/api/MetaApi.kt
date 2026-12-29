package ro.agridrone.core.data.api.generated.api

import ro.agridrone.core.data.api.generated.infrastructure.CollectionFormats.*
import retrofit2.http.*
import retrofit2.Response
import okhttp3.RequestBody
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

import ro.agridrone.core.data.api.generated.model.ClassInfo
import ro.agridrone.core.data.api.generated.model.HealthResponse

interface MetaApi {
    /**
     * Healthz
     * 
     * Responses:
     *  - 200: Successful Response
     *  - 503: One or more dependencies are down
     *
     * @return [HealthResponse]
     */
    @GET("api/v1/healthz")
    suspend fun healthzApiV1HealthzGet(): Response<HealthResponse>

    /**
     * List Classes
     * Return every class code from contracts §5.
     * Responses:
     *  - 200: Successful Response
     *
     * @return [kotlin.collections.List<ClassInfo>]
     */
    @GET("api/v1/meta/classes")
    suspend fun listClassesApiV1MetaClassesGet(): Response<kotlin.collections.List<ClassInfo>>

}
