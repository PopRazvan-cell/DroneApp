package ro.agridrone.drone.dji

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DjiProductEvaluatorTest {
    @Test
    fun `Mini 2 este acceptat`() {
        val status = DjiProductEvaluator.evaluate("DJI Mini 2", modelKnown = true, isMini2 = true, "01.07.0200")
        assertTrue(status.connected)
        assertTrue(status.accepted)
        assertNull(status.rejectionMessage)
    }

    @Test
    fun `modelul inca necunoscut nu este refuzat`() {
        val status = DjiProductEvaluator.evaluate(null, modelKnown = false, isMini2 = false, null)
        assertTrue(status.connected)
        assertFalse(status.accepted)
        assertNull(status.rejectionMessage)
    }

    @Test
    fun `alt model este refuzat cu mesaj`() {
        val status = DjiProductEvaluator.evaluate("Mavic Mini", modelKnown = true, isMini2 = false, null)
        assertFalse(status.accepted)
        assertEquals(
            "Model DJI neacceptat: Mavic Mini. Aplicația suportă doar DJI Mini 2.",
            status.rejectionMessage,
        )
    }
}
