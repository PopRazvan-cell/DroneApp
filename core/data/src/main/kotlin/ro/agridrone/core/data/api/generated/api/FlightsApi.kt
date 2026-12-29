package ro.agridrone.core.data.api.generated.api

import ro.agridrone.core.data.api.generated.infrastructure.CollectionFormats.*
import retrofit2.http.*
import retrofit2.Response
import okhttp3.RequestBody
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

import ro.agridrone.core.data.api.generated.model.FlightCreate
import ro.agridrone.core.data.api.generated.model.FlightOut
import ro.agridrone.core.data.api.generated.model.HTTPValidationError
import ro.agridrone.core.data.api.generated.model.PageFlightOut

interface FlightsApi {
    /**
     * Create Flight
     * 
     * Responses:
     *  - 201: Successful Response
     *  - 422: Validation Error
     *
     * @param flightCreate 
     * @return [FlightOut]
     */
    @POST("api/v1/flights")
    suspend fun createFlightApiV1FlightsPost(@Body flightCreate: FlightCreate): Response<FlightOut>

    /**
     * Get Flight
     * 
     * Responses:
     *  - 200: Successful Response
     *  - 422: Validation Error
     *
     * @param flightId 
     * @return [FlightOut]
     */
    @GET("api/v1/flights/{flight_id}")
    suspend fun getFlightApiV1FlightsFlightIdGet(@Path("flight_id") flightId: java.util.UUID): Response<FlightOut>

    /**
     * List Flights
     * 
     * Responses:
     *  - 200: Successful Response
     *  - 422: Validation Error
     *
     * @param parcelId  (optional)
     * @param from  (optional)
     * @param to  (optional)
     * @param type  (optional)
     * @param limit  (optional, default to 50)
     * @param offset  (optional, default to 0)
     * @return [PageFlightOut]
     */
    @GET("api/v1/flights")
    suspend fun listFlightsApiV1FlightsGet(@Query("parcel_id") parcelId: java.util.UUID? = null, @Query("from") from: java.time.OffsetDateTime? = null, @Query("to") to: java.time.OffsetDateTime? = null, @Query("type") type: kotlin.String? = null, @Query("limit") limit: kotlin.Int? = 50, @Query("offset") offset: kotlin.Int? = 0): Response<PageFlightOut>

}
