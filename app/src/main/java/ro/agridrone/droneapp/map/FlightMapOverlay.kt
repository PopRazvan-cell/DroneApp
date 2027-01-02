package ro.agridrone.droneapp.map

import ro.agridrone.drone.api.Telemetry

data class FlightMapOverlay(
    val telemetry: Telemetry,
    val completedPointIndices: Set<Int>,
    val missedPointIndices: Set<Int>,
)
