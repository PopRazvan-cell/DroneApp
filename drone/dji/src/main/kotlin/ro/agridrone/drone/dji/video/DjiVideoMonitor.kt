package ro.agridrone.drone.dji.video

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class DjiVideoStatus(
    val surfaceReady: Boolean = false,
    val listenerRegistered: Boolean = false,
    val codecCreated: Boolean = false,
    val surfaceWidth: Int = 0,
    val surfaceHeight: Int = 0,
    val framesReceived: Long = 0L,
    val lastFrameSize: Int = 0,
    val lastFrameAtMs: Long = 0L,
    val decoderWidth: Int = 0,
    val decoderHeight: Int = 0,
    val decoderOk: Boolean = false,
    val decoderName: String? = null,
)

object DjiVideoMonitor {
    private val lock = Any()
    private val _status = MutableStateFlow(DjiVideoStatus())
    val status: StateFlow<DjiVideoStatus> = _status.asStateFlow()

    private var internalFrames: Long = 0L
    private var internalLastFrameSize: Int = 0
    private var internalLastFrameAtMs: Long = 0L
    private var lastPublishedAtMs: Long = 0L

    internal fun onSurfaceCreated() {
        synchronized(lock) {
            _status.update { it.copy(surfaceReady = true) }
        }
    }

    internal fun onListenerRegistered(registered: Boolean) {
        synchronized(lock) {
            _status.update { it.copy(listenerRegistered = registered) }
        }
    }

    internal fun onSurfaceSizeChanged(
        width: Int,
        height: Int,
    ) {
        synchronized(lock) {
            _status.update {
                it.copy(
                    surfaceWidth = width,
                    surfaceHeight = height,
                )
            }
        }
    }

    internal fun onCodecCreated(
        width: Int,
        height: Int,
        decoderName: String?,
    ) {
        synchronized(lock) {
            _status.update {
                it.copy(
                    codecCreated = true,
                    surfaceWidth = width,
                    surfaceHeight = height,
                    decoderName = decoderName,
                )
            }
        }
    }

    internal fun onDecoderStatus(
        width: Int,
        height: Int,
        decoderOk: Boolean,
    ) {
        synchronized(lock) {
            _status.update {
                it.copy(
                    decoderWidth = width,
                    decoderHeight = height,
                    decoderOk = decoderOk,
                )
            }
        }
    }

    internal fun onSurfaceDestroyed() {
        synchronized(lock) {
            internalFrames = 0L
            internalLastFrameSize = 0
            internalLastFrameAtMs = 0L
            lastPublishedAtMs = 0L
            _status.value = DjiVideoStatus()
        }
    }

    internal fun onFrame(size: Int) {
        synchronized(lock) {
            val now = System.currentTimeMillis()
            internalFrames += 1L
            internalLastFrameSize = size
            internalLastFrameAtMs = now
            if (lastPublishedAtMs == 0L || now - lastPublishedAtMs >= PUBLISH_INTERVAL_MS) {
                lastPublishedAtMs = now
                _status.update {
                    it.copy(
                        framesReceived = internalFrames,
                        lastFrameSize = internalLastFrameSize,
                        lastFrameAtMs = internalLastFrameAtMs,
                    )
                }
            }
        }
    }

    private const val PUBLISH_INTERVAL_MS = 500L
}
