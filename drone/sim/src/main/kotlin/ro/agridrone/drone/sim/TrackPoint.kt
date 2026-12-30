package ro.agridrone.drone.sim

data class TrackPoint(
    val timestampMs: Long,
    val latitude: Double,
    val longitude: Double,
    val altitudeRelativeM: Double,
)
