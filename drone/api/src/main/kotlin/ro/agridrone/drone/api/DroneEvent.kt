package ro.agridrone.drone.api

sealed interface DroneEvent {
    val timestampMs: Long

    data class PhotoTaken(
        val photo: PhotoInfo,
    ) : DroneEvent {
        override val timestampMs: Long
            get() = photo.timestampMs
    }

    data class PhotoRefused(
        val reason: String,
        override val timestampMs: Long,
    ) : DroneEvent

    data class LowBattery(
        val batteryPct: Double,
        val thresholdPct: Double,
        override val timestampMs: Long,
    ) : DroneEvent

    data class SignalLost(
        override val timestampMs: Long,
    ) : DroneEvent

    data class SignalRestored(
        override val timestampMs: Long,
    ) : DroneEvent

    data class PilotOverride(
        val reason: String,
        override val timestampMs: Long,
    ) : DroneEvent

    data class ReturnToHomeStarted(
        val automatic: Boolean,
        override val timestampMs: Long,
    ) : DroneEvent

    data class Landed(
        override val timestampMs: Long,
    ) : DroneEvent

    data class Error(
        val code: String,
        val message: String,
        override val timestampMs: Long,
    ) : DroneEvent
}
