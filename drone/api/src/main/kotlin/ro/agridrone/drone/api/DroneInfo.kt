package ro.agridrone.drone.api

data class DroneInfo(
    val model: String,
    val firmwareVersion: String,
    val serialNumber: String,
    val homeLatitude: Double,
    val homeLongitude: Double,
    val simulated: Boolean = false,
)
