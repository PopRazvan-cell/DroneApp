@file:Suppress("MagicNumber")

package ro.agridrone.drone.dji.video

import android.content.Context
import android.graphics.SurfaceTexture
import android.os.Handler
import android.os.Looper
import android.view.TextureView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import dji.sdk.camera.VideoFeeder
import dji.sdk.codec.DJICodecManager

/** Videoul dronei. [decoderName] null = decodorul implicit al SDK-ului; schimbarea lui recreează decodorul. */
@Composable
fun FpvView(
    modifier: Modifier = Modifier,
    decoderName: String? = H264Decoders.recommended,
) {
    key(decoderName) {
        AndroidView(
            modifier = modifier,
            factory = { context -> DjiVideoTextureView(context, decoderName) },
        )
    }
}

private class DjiVideoTextureView(
    context: Context,
    private val decoderName: String?,
) : TextureView(context) {
    /** Thread-ul video DJI nu are voie să trimită date cât timp decodorul este distrus. */
    private val codecLock = Any()
    private var codecManager: DJICodecManager? = null
    private var videoDataListener: VideoFeeder.VideoDataListener? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val decoderStatsRunnable =
        object : Runnable {
            override fun run() {
                val manager = codecManager
                if (manager != null) {
                    DjiVideoMonitor.onDecoderStatus(
                        width = manager.videoWidth ?: 0,
                        height = manager.videoHeight ?: 0,
                        decoderOk = runCatching { manager.isDecoderOK }.getOrDefault(false),
                    )
                    mainHandler.postDelayed(this, DECODER_STATS_INTERVAL_MS)
                }
            }
        }
    private val textureListener =
        object : SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(
                surfaceTexture: SurfaceTexture,
                width: Int,
                height: Int,
            ) {
                DjiVideoMonitor.onSurfaceCreated()
                DjiVideoMonitor.onSurfaceSizeChanged(width, height)
                if (codecManager == null) {
                    val created =
                        DJICodecManager(
                            context,
                            surfaceTexture,
                            width,
                            height,
                            DJICodecManager.VideoSource.CAMERA,
                        )
                    decoderName?.let(created::setCodecName)
                    synchronized(codecLock) { codecManager = created }
                    DjiVideoMonitor.onCodecCreated(width, height, decoderName)
                    mainHandler.removeCallbacks(decoderStatsRunnable)
                    mainHandler.post(decoderStatsRunnable)
                }
                if (videoDataListener == null) {
                    videoDataListener =
                        VideoFeeder.VideoDataListener { videoBuffer, size ->
                            DjiVideoMonitor.onFrame(size)
                            synchronized(codecLock) {
                                codecManager?.sendDataToDecoder(
                                    videoBuffer,
                                    size,
                                    DJICodecManager.VideoSource.CAMERA,
                                )
                            }
                        }
                    val added =
                        videoDataListener?.let { listener ->
                            VideoFeeder.getInstance().primaryVideoFeed?.addVideoDataListener(listener)
                        } == true
                    DjiVideoMonitor.onListenerRegistered(added)
                }
            }

            override fun onSurfaceTextureSizeChanged(
                surfaceTexture: SurfaceTexture,
                width: Int,
                height: Int,
            ) {
                DjiVideoMonitor.onSurfaceSizeChanged(width, height)
                codecManager?.onSurfaceSizeChanged(ROTATION_ZERO, width, height)
            }

            override fun onSurfaceTextureDestroyed(surfaceTexture: SurfaceTexture): Boolean {
                cleanup()
                return true
            }

            override fun onSurfaceTextureUpdated(surfaceTexture: SurfaceTexture): Unit = Unit
        }

    init {
        surfaceTextureListener = textureListener
    }

    override fun onDetachedFromWindow() {
        cleanup()
        super.onDetachedFromWindow()
    }

    private fun cleanup() {
        mainHandler.removeCallbacks(decoderStatsRunnable)
        videoDataListener?.let { listener ->
            runCatching {
                VideoFeeder.getInstance().primaryVideoFeed?.removeVideoDataListener(listener)
            }
        }
        videoDataListener = null
        synchronized(codecLock) {
            runCatching { codecManager?.cleanSurface() }
            runCatching { codecManager?.destroyCodec() }
            codecManager = null
        }
        DjiVideoMonitor.onSurfaceDestroyed()
    }

    private companion object {
        const val ROTATION_ZERO = 0
        const val DECODER_STATS_INTERVAL_MS = 1_000L
    }
}
