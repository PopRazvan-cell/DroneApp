package ro.agridrone.drone.dji.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class H264DecodersTest {
    private val software = listOf("c2.android.avc.decoder", "OMX.google.h264.decoder")

    @Test
    fun `decodorul Exynos este inlocuit cu cel software`() {
        assertEquals(
            "c2.android.avc.decoder",
            H264Decoders.recommend("c2.exynos.h264.decoder", software, "panther"),
        )
        assertEquals(
            "c2.android.avc.decoder",
            H264Decoders.recommend("OMX.Exynos.avc.dec", software, "samsungexynos"),
        )
    }

    @Test
    fun `cipul Exynos este recunoscut si dupa hardware`() {
        assertEquals("c2.android.avc.decoder", H264Decoders.recommend(null, software, "s5e8825"))
    }

    @Test
    fun `foloseste numele OMX cand cel Codec2 lipseste`() {
        assertEquals(
            "OMX.google.h264.decoder",
            H264Decoders.recommend("OMX.Exynos.avc.dec", listOf("OMX.google.h264.decoder"), "exynos850"),
        )
    }

    @Test
    fun `Snapdragon pastreaza decodorul hardware`() {
        assertNull(H264Decoders.recommend("c2.qti.avc.decoder", software, "qcom"))
    }

    @Test
    fun `fara decodor software ramane cel implicit`() {
        assertNull(H264Decoders.recommend("c2.exynos.h264.decoder", listOf("c2.exynos.h264.decoder"), "s5e8825"))
    }

    @Test
    fun `schimbarea trece prin toate variantele si revine la implicit`() {
        val seen = generateSequence(H264Decoders.next(null, software)) { H264Decoders.next(it, software) }
        assertEquals(software, seen.take(2).toList())
        assertNull(H264Decoders.next(software.last(), software))
        assertNull(H264Decoders.next(null, emptyList()))
    }
}
