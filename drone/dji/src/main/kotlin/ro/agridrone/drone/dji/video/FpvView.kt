@file:Suppress("MagicNumber")

package ro.agridrone.drone.dji.video

import android.content.Context
import android.graphics.SurfaceTexture
import android.view.TextureView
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
        factory = { context -> DjiVideoTextureView(context) },
    )
}

private class DjiVideoTextureView(
    context: Context,
) : TextureView(context),
    TextureView.SurfaceTextureListener {
    private var codecManager: DJICodecManager? = null
    private val videoDataListener =
        VideoFeeder.VideoDataListener { videoBuffer, size ->
            codecManager?.sendDataToDecoder(
                videoBuffer,
                size,
                UsbAccessoryService.VideoStreamSource.Camera.getIndex(),
            )
        }

    init {
        surfaceTextureListener = this
    }

    override fun onSurfaceTextureAvailable(
        surface: SurfaceTexture,
        width: Int,
        height: Int,
    ) {
        cleanup()
        codecManager =
            DJICodecManager(
                context,
                surface,
                width,
                height,
                UsbAccessoryService.VideoStreamSource.Camera,
            )
        VideoFeeder.getInstance().primaryVideoFeed?.addVideoDataListener(videoDataListener)
    }

    override fun onSurfaceTextureSizeChanged(
        surface: SurfaceTexture,
        width: Int,
        height: Int,
    ) {
        codecManager?.onSurfaceSizeChanged(ROTATION_ZERO, width, height)
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        cleanup()
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture): Unit = Unit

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
    }

    private companion object {
        const val ROTATION_ZERO = 0
    }
}
