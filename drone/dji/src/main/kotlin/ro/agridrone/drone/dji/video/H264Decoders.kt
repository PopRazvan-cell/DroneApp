package ro.agridrone.drone.dji.video

import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build

/**
 * Decodoarele H.264 ale telefonului. Cel hardware Exynos nu afișează fluxul DJI
 * (Samsung A53, Pixel 6a/7; Mobile-SDK-Android #1248), așa că acolo recomandăm unul software.
 */
object H264Decoders {
    val available: List<String> by lazy {
        MediaCodecList(MediaCodecList.ALL_CODECS)
            .codecInfos
            .filter { info ->
                !info.isEncoder &&
                    info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_AVC, ignoreCase = true) }
            }.map { it.name }
    }

    val systemDefault: String? by lazy {
        MediaCodecList(MediaCodecList.REGULAR_CODECS).findDecoderForFormat(
            MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, FEED_WIDTH, FEED_HEIGHT),
        )
    }

    /** Null înseamnă că SDK-ul DJI rămâne pe decodorul lui implicit. */
    val recommended: String? by lazy { recommend(systemDefault, available, Build.HARDWARE.orEmpty()) }

    /** Următoarea variantă de încercat: implicit, apoi fiecare decodor disponibil, apoi de la capăt. */
    fun next(current: String?): String? = next(current, available)

    internal fun recommend(
        systemDefault: String?,
        available: List<String>,
        hardware: String,
    ): String? {
        val isExynos =
            systemDefault?.contains("exynos", ignoreCase = true) == true ||
                EXYNOS_HARDWARE_PREFIXES.any { hardware.startsWith(it, ignoreCase = true) }
        return if (isExynos) SOFTWARE_DECODERS.firstOrNull { it in available } else null
    }

    internal fun next(
        current: String?,
        available: List<String>,
    ): String? {
        val options = listOf(null) + available
        return options[(options.indexOf(current) + 1) % options.size]
    }

    private val EXYNOS_HARDWARE_PREFIXES = listOf("exynos", "s5e")
    private val SOFTWARE_DECODERS = listOf("c2.android.avc.decoder", "OMX.google.h264.decoder")
    private const val FEED_WIDTH = 1280
    private const val FEED_HEIGHT = 720
}
