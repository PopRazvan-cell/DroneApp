@file:Suppress("MagicNumber")

package ro.agridrone.drone.dji.video

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import dji.midware.usb.P3.UsbAccessoryService
import dji.sdk.camera.VideoFeeder
import dji.sdk.codec.DJICodecManager

@Composable
fun FpvView(modifier: Modifier = Modifier) {
    AndroidView(
        modifier = modifier,
        factory = { context -> DjiFpvSurfaceView(context) },
    )
}

private class DjiFpvSurfaceView(
    context: Context,
) : SurfaceView(context),
    SurfaceHolder.Callback {
    private var codecManager: DJICodecManager? = null
    private var surfaceHolder: SurfaceHolder? = null
    private var surfaceWidth = 0
    private var surfaceHeight = 0
    private var listenerRegistered = false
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
    private val videoDataListener =
        VideoFeeder.VideoDataListener { videoBuffer, size ->
            DjiVideoMonitor.onFrame(size)
            codecManager?.sendDataToDecoder(
                videoBuffer,
                size,
                UsbAccessoryService.VideoStreamSource.Camera.getIndex(),
            )
        }

    init {
        holder.addCallback(this)
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        surfaceHolder = holder
        DjiVideoMonitor.onSurfaceCreated()
        ensureListener()
        ensureCodec()
    }

    override fun surfaceChanged(
        holder: SurfaceHolder,
        format: Int,
        width: Int,
        height: Int,
    ) {
        surfaceHolder = holder
        surfaceWidth = width
        surfaceHeight = height
        DjiVideoMonitor.onSurfaceSizeChanged(width, height)
        ensureListener()
        ensureCodec()
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        cleanup()
    }

    override fun onDetachedFromWindow() {
        cleanup()
        super.onDetachedFromWindow()
    }

    private fun ensureListener() {
        if (listenerRegistered) {
            return
        }
        val added =
            VideoFeeder.getInstance().primaryVideoFeed?.addVideoDataListener(videoDataListener) == true
        if (added) {
            listenerRegistered = true
        }
        DjiVideoMonitor.onListenerRegistered(added)
    }

    private fun ensureCodec() {
        val holder = surfaceHolder ?: return
        if (surfaceWidth <= 0 || surfaceHeight <= 0) {
            return
        }
        val existing = codecManager
        if (existing == null) {
            codecManager =
                DJICodecManager(
                    context,
                    holder,
                    surfaceWidth,
                    surfaceHeight,
                    UsbAccessoryService.VideoStreamSource.Camera,
                )
            DjiVideoMonitor.onCodecCreated(surfaceWidth, surfaceHeight)
            mainHandler.removeCallbacks(decoderStatsRunnable)
            mainHandler.post(decoderStatsRunnable)
        } else {
            runCatching { existing.onSurfaceSizeChanged(ROTATION_ZERO, surfaceWidth, surfaceHeight) }
        }
    }

    private fun cleanup() {
        mainHandler.removeCallbacks(decoderStatsRunnable)
        if (listenerRegistered) {
            runCatching {
                VideoFeeder.getInstance().primaryVideoFeed?.removeVideoDataListener(videoDataListener)
            }
            listenerRegistered = false
        }
        runCatching {
            codecManager?.cleanSurface()
            codecManager?.destroyCodec()
        }
        codecManager = null
        DjiVideoMonitor.onSurfaceDestroyed()
    }

    private companion object {
        const val ROTATION_ZERO = 0
        const val DECODER_STATS_INTERVAL_MS = 1_000L
    }
}
