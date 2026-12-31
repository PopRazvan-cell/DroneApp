package ro.agridrone.drone.dji.video

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class DjiVideoStatus(
    val surfaceReady: Boolean = false,
    val listenerRegistered: Boolean = false,
    val framesReceived: Long = 0L,
    val lastFrameSize: Int = 0,
    val lastFrameAtMs: Long = 0L,
)

object DjiVideoMonitor {
    private val lock = Any()
    private val _status = MutableStateFlow(DjiVideoStatus())
    val status: StateFlow<DjiVideoStatus> = _status.asStateFlow()

    internal fun onSurfaceCreated(listenerRegistered: Boolean) {
        synchronized(lock) {
            _status.update {
                it.copy(
                    surfaceReady = true,
                    listenerRegistered = listenerRegistered,
                )
            }
        }
    }

    internal fun onSurfaceDestroyed() {
        synchronized(lock) {
            _status.value = DjiVideoStatus()
        }
    }

    internal fun onFrame(size: Int) {
        synchronized(lock) {
            _status.update {
                it.copy(
                    framesReceived = it.framesReceived + 1L,
                    lastFrameSize = size,
                    lastFrameAtMs = System.currentTimeMillis(),
                )
            }
        }
    }
}
