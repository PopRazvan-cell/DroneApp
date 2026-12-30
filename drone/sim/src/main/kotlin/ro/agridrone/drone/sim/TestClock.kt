package ro.agridrone.drone.sim

import ro.agridrone.drone.api.DroneClock

/**
 * Ceas controlabil pentru simulare deterministă. `advanceBy` avansează timpul
 * în pași de maximum 100 ms și notifică simulatoarele înregistrate.
 */
class TestClock(
    startMs: Long = 0L,
) : DroneClock {
    private var currentMs: Long = startMs
    private val listeners = mutableListOf<(Long) -> Unit>()

    override fun nowMs(): Long = currentMs

    fun advanceBy(deltaMs: Long) {
        require(deltaMs >= 0L) { "deltaMs trebuie să fie >= 0" }
        var remaining = deltaMs
        while (remaining > 0L) {
            val step = minOf(remaining, STEP_MS)
            currentMs += step
            listeners.toList().forEach { listener -> listener(step) }
            remaining -= step
        }
    }

    fun advanceBySeconds(seconds: Double) {
        require(seconds >= 0.0) { "seconds trebuie să fie >= 0" }
        advanceBy((seconds * MILLIS_PER_SECOND).toLong())
    }

    internal fun addAdvanceListener(listener: (Long) -> Unit) {
        listeners += listener
    }

    internal fun removeAdvanceListener(listener: (Long) -> Unit) {
        listeners -= listener
    }

    companion object {
        const val STEP_MS = 100L
        private const val MILLIS_PER_SECOND = 1_000.0
    }
}

class SystemDroneClock : DroneClock {
    override fun nowMs(): Long = System.currentTimeMillis()
}
