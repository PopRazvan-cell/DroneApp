package ro.agridrone.drone.dji

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DjiLocationValidatorTest {
    @Test
    fun acceptsValidCoordinates() {
        assertTrue(DjiLocationValidator.isValid(44.4268, 26.1025))
    }

    @Test
    fun rejectsMissingCoordinates() {
        assertFalse(DjiLocationValidator.isValid(null, 26.1025))
        assertFalse(DjiLocationValidator.isValid(44.4268, null))
        assertFalse(DjiLocationValidator.isValid(null, null))
    }

    @Test
    fun rejectsNanAndOutOfRangeCoordinates() {
        assertFalse(DjiLocationValidator.isValid(Double.NaN, 26.1025))
        assertFalse(DjiLocationValidator.isValid(44.4268, Double.NaN))
        assertFalse(DjiLocationValidator.isValid(91.0, 26.1025))
        assertFalse(DjiLocationValidator.isValid(44.4268, 181.0))
    }

    @Test
    fun rejectsNullIslandPlaceholder() {
        assertFalse(DjiLocationValidator.isValid(0.0, 0.0))
    }
}
