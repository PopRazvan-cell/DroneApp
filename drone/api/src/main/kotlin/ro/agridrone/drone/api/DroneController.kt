package ro.agridrone.drone.api

import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

interface DroneController {
    val telemetry: StateFlow<Telemetry>
    val events: SharedFlow<DroneEvent>

    suspend fun connect(): Result<DroneInfo>

    suspend fun takeOff(): Result<Unit>

    suspend fun land(): Result<Unit>

    suspend fun returnToHome(): Result<Unit>

    suspend fun enableVirtualStick(): Result<Unit>

    suspend fun disableVirtualStick(): Result<Unit>

    fun sendVelocity(cmd: VelocityCommand)

    suspend fun setGimbalPitch(deg: Float): Result<Unit>

    suspend fun shootPhoto(): Result<PhotoInfo>
}
