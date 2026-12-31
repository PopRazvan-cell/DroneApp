@file:Suppress("MagicNumber")

package ro.agridrone.drone.dji.video

import android.content.Context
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
        cleanup()
        codecManager =
            DJICodecManager(
                context,
                holder,
                width,
                height,
                UsbAccessoryService.VideoStreamSource.Camera,
            )
        val registered =
            VideoFeeder.getInstance().primaryVideoFeed?.addVideoDataListener(videoDataListener) == true
        DjiVideoMonitor.onSurfaceCreated(listenerRegistered = registered)
    }

    override fun surfaceChanged(
        holder: SurfaceHolder,
        format: Int,
        width: Int,
        height: Int,
    ): Unit = Unit

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        cleanup()
    }

    override fun onDetachedFromWindow() {
        cleanup()
        super.onDetachedFromWindow()
    }

    private fun cleanup() {
        runCatching {
            VideoFeeder.getInstance().primaryVideoFeed?.removeVideoDataListener(videoDataListener)
        }
        runCatching {
            codecManager?.cleanSurface()
            codecManager?.destroyCodec()
        }
        codecManager = null
        DjiVideoMonitor.onSurfaceDestroyed()
    }
}
