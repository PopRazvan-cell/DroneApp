package ro.agridrone.core.data.util

import java.security.SecureRandom
import java.util.UUID

object UuidV7 {
    private const val VERSION_7 = 0x7000L
    private const val TIMESTAMP_MASK = 0x0000FFFFFFFFFFFFL
    private const val TIMESTAMP_SHIFT = 16
    private const val RAND_A_MASK = 0xFFF
    private const val RAND_B_MASK = 0x3FFFFFFFFFFFFFFFL
    private val random = SecureRandom()

    @Synchronized
    fun next(nowMillis: Long = System.currentTimeMillis()): String {
        val timestamp = nowMillis and TIMESTAMP_MASK
        val randA = random.nextInt(RAND_A_MASK).toLong()
        val mostSignificantBits = (timestamp shl TIMESTAMP_SHIFT) or VERSION_7 or randA
        val leastSignificantBits = (random.nextLong() and RAND_B_MASK) or Long.MIN_VALUE
        return UUID(mostSignificantBits, leastSignificantBits).toString()
    }
}
