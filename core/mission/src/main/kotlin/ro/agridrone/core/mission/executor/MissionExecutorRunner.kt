package ro.agridrone.core.mission.executor

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Rulează executorul pe un dispatcher dedicat la 10 Hz. Un al doilea task trimite
 * heartbeat-ul de Virtual Stick în timp ce tick-ul este suspendat într-o operațiune
 * de cameră sau de conectare.
 */
class MissionExecutorRunner(
    private val executor: MissionExecutor,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val periodMs: Long = 100L,
    private val nowMsProvider: () -> Long = { System.currentTimeMillis() },
) {
    fun start(scope: CoroutineScope): Job =
        scope.launch(dispatcher) {
            val keepAlive =
                launch {
                    while (isActive && !executor.isTerminal()) {
                        delay(periodMs)
                        executor.heartbeat()
                    }
                }
            try {
                while (isActive && !executor.isTerminal()) {
                    executor.tick(nowMsProvider())
                    delay(periodMs)
                }
            } finally {
                keepAlive.cancel()
            }
        }
}
