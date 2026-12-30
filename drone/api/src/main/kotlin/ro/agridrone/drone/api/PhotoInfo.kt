package ro.agridrone.drone.api

data class PhotoInfo(
    val sequenceNumber: Int,
    val fileName: String,
    val timestampMs: Long,
    val latitude: Double,
    val longitude: Double,
    val altitudeRelativeM: Double,
)
