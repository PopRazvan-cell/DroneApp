@file:Suppress("LongMethod", "MagicNumber", "ReturnCount", "TooManyFunctions")

package ro.agridrone.core.mission.safety

import ro.agridrone.core.mission.MissionPlan
import ro.agridrone.core.mission.executor.JournalEvent
import ro.agridrone.core.mission.executor.MissionRunJournal
import ro.agridrone.core.model.RunEventType
import ro.agridrone.drone.api.DroneController
import ro.agridrone.drone.api.Telemetry
import ro.agridrone.drone.api.VelocityCommand
import java.util.Locale

data class SafetyConfig(
    val geofenceBufferM: Double = DEFAULT_GEOFENCE_BUFFER_M,
    val geofenceRthDelayMs: Long = DEFAULT_GEOFENCE_RTH_DELAY_MS,
    val telemetryStaleHoverMs: Long = DEFAULT_TELEMETRY_STALE_HOVER_MS,
    val telemetryStaleRthMs: Long = DEFAULT_TELEMETRY_STALE_RTH_MS,
    val maxAltitudeM: Double? = null,
    val maxDistanceM: Double? = null,
    val minBatteryPct: Double? = null,
    val altitudeToleranceM: Double = DEFAULT_ALTITUDE_TOLERANCE_M,
    val descentSpeedMs: Double = DEFAULT_DESCENT_SPEED_MS,
) {
    init {
        require(geofenceBufferM >= DEFAULT_GEOFENCE_BUFFER_M) {
            "Bufferul geofence nu poate fi sub $DEFAULT_GEOFENCE_BUFFER_M m."
        }
        require(geofenceRthDelayMs in 0L..DEFAULT_GEOFENCE_RTH_DELAY_MS) {
            "Întârzierea RTH după geofence nu poate depăși ${DEFAULT_GEOFENCE_RTH_DELAY_MS} ms."
        }
        require(telemetryStaleHoverMs in 1L..DEFAULT_TELEMETRY_STALE_HOVER_MS) {
            "Pragul de hover pentru telemetrie poate fi doar mai strict (maxim 1000 ms)."
        }
        require(telemetryStaleRthMs in telemetryStaleHoverMs..DEFAULT_TELEMETRY_STALE_RTH_MS) {
            "Pragul de RTH pentru telemetrie poate fi doar mai strict (maxim 2000 ms)."
        }
        maxAltitudeM?.let {
            require(it in 1.0..HARD_MAX_ALTITUDE_M) {
                "Pragul de altitudine nu poate depăși $HARD_MAX_ALTITUDE_M m."
            }
        }
        maxDistanceM?.let { require(it > 0.0) { "Pragul de distanță trebuie să fie pozitiv." } }
        minBatteryPct?.let { require(it in 0.0..100.0) { "Pragul de baterie trebuie să fie între 0 și 100." } }
        require(altitudeToleranceM in 0.0..MAX_ALTITUDE_TOLERANCE_M) {
            "Toleranța de altitudine este prea mare."
        }
        require(descentSpeedMs > 0.0) { "Viteza de coborâre trebuie să fie pozitivă." }
    }

    companion object {
        const val HARD_MAX_ALTITUDE_M = 120.0
        const val DEFAULT_GEOFENCE_BUFFER_M = 2.0
        const val DEFAULT_GEOFENCE_RTH_DELAY_MS = 10_000L
        const val DEFAULT_TELEMETRY_STALE_HOVER_MS = 1_000L
        const val DEFAULT_TELEMETRY_STALE_RTH_MS = 2_000L
        const val DEFAULT_ALTITUDE_TOLERANCE_M = 0.3
        const val MAX_ALTITUDE_TOLERANCE_M = 2.0
        const val DEFAULT_DESCENT_SPEED_MS = 2.0
    }
}

enum class SafetyRule {
    PILOT_ABORT,
    PILOT_RTH,
    PILOT_OVERRIDE,
    SIGNAL_LOST,
    TELEMETRY_STALE,
    BATTERY_LOW,
    GEOFENCE_BREACH,
    ALTITUDE_EXCEEDED,
    DISTANCE_EXCEEDED,
}

sealed interface SafetyDirective {
    val rule: SafetyRule
    val message: String

    data class Pause(
        override val rule: SafetyRule,
        override val message: String,
    ) : SafetyDirective

    data class Rth(
        override val rule: SafetyRule,
        override val message: String,
        val resumePointIndex: Int? = null,
    ) : SafetyDirective

    data class BatterySwap(
        override val rule: SafetyRule,
        override val message: String,
        val resumePointIndex: Int?,
    ) : SafetyDirective

    data class Descend(
        override val rule: SafetyRule,
        override val message: String,
        val targetAltitudeM: Double,
    ) : SafetyDirective
}

class SafetyMonitor(
    private val mission: MissionPlan,
    private val controller: DroneController,
    private val journal: MissionRunJournal,
    private val config: SafetyConfig = SafetyConfig(),
    private val progressProvider: () -> Int? = { null },
    private val directiveHandler: ((SafetyDirective) -> Unit)? = null,
) {
    val maxAltitudeLimitM: Double =
        minOf(
            HardwareLimits.MAX_ALTITUDE_M,
            mission.limits.maxAltitudeM,
            config.maxAltitudeM ?: HardwareLimits.MAX_ALTITUDE_M,
        )
    val maxDistanceLimitM: Double =
        minOf(mission.limits.maxDistanceM, config.maxDistanceM ?: mission.limits.maxDistanceM)
    val minBatteryThresholdPct: Double =
        maxOf(mission.limits.minBatteryPctToContinue, config.minBatteryPct ?: 0.0)

    private var lastTelemetryTimestampMs: Long? = null
    private var lastTelemetryChangeMonitorMs: Long? = null
    private var seenConnected = false
    private var signalLostLatched = false
    private var staleHoverTriggered = false
    private var staleRthTriggered = false
    private var batteryLatched = false
    private var geofenceBreachLatched = false
    private var geofenceBreachStartedAtMs: Long? = null
    private var geofenceRthTriggered = false
    private var distanceLatched = false
    private var altitudeLatched = false
    private var pilotInterventionActive = false

    suspend fun tick(nowMs: Long) {
        val telemetry = controller.telemetry.value
        updateTelemetryFreshness(nowMs, telemetry)
        if (telemetry.isConnected) {
            seenConnected = true
        }
        if (pilotInterventionActive) {
            return
        }

        if (handleSignalLoss(nowMs, telemetry)) {
            return
        }
        if (handleTelemetryStale(nowMs)) {
            return
        }
        if (handleBattery(nowMs, telemetry)) {
            return
        }
        if (handleGeofence(nowMs, telemetry)) {
            return
        }
        if (handleDistance(nowMs, telemetry)) {
            return
        }
        handleAltitude(nowMs, telemetry)
    }

    fun notifyPilotIntervention() {
        pilotInterventionActive = true
        geofenceBreachLatched = false
        geofenceBreachStartedAtMs = null
        geofenceRthTriggered = false
    }

    fun notifyPilotResume() {
        pilotInterventionActive = false
    }

    private fun updateTelemetryFreshness(
        nowMs: Long,
        telemetry: Telemetry,
    ) {
        val timestamp = telemetry.timestampMs
        if (lastTelemetryTimestampMs == null || timestamp != lastTelemetryTimestampMs) {
            lastTelemetryTimestampMs = timestamp
            lastTelemetryChangeMonitorMs = nowMs
        } else if (lastTelemetryChangeMonitorMs == null) {
            lastTelemetryChangeMonitorMs = nowMs
        }
    }

    private suspend fun handleSignalLoss(
        nowMs: Long,
        telemetry: Telemetry,
    ): Boolean {
        val signalLost =
            telemetry.isSignalLost ||
                (seenConnected && telemetry.rcSignalPct <= 0 && telemetry.isConnected)
        if (!signalLost) {
            signalLostLatched = false
            return false
        }
        if (!signalLostLatched) {
            signalLostLatched = true
            journal.record(
                JournalEvent(
                    type = RunEventType.SIGNAL_LOST,
                    timestampMs = nowMs,
                    details = mapOf("rc_signal_pct" to telemetry.rcSignalPct.toString()),
                ),
            )
            controller.disableVirtualStick()
            directiveHandler?.invoke(
                SafetyDirective.Rth(
                    rule = SafetyRule.SIGNAL_LOST,
                    message = "Semnalul RC a fost pierdut; RTH nativ preia controlul.",
                ),
            )
        }
        controller.disableVirtualStick()
        return true
    }

    private suspend fun handleTelemetryStale(nowMs: Long): Boolean {
        if (!seenConnected) {
            return false
        }
        val staleMs = (nowMs - (lastTelemetryChangeMonitorMs ?: nowMs)).coerceAtLeast(0L)
        if (staleMs >= config.telemetryStaleRthMs) {
            if (!staleRthTriggered) {
                if (!staleHoverTriggered) {
                    staleHoverTriggered = true
                    journal.record(
                        JournalEvent(
                            type = RunEventType.ERROR,
                            timestampMs = nowMs,
                            details =
                                mapOf(
                                    "code" to "telemetry_stale_hover",
                                    "stale_ms" to staleMs.toString(),
                                ),
                        ),
                    )
                }
                staleRthTriggered = true
                journal.record(
                    JournalEvent(
                        type = RunEventType.ERROR,
                        timestampMs = nowMs,
                        details =
                            mapOf(
                                "code" to "telemetry_stale_rth",
                                "stale_ms" to staleMs.toString(),
                            ),
                    ),
                )
                controller.disableVirtualStick()
                controller.returnToHome()
                directiveHandler?.invoke(
                    SafetyDirective.Rth(
                        rule = SafetyRule.TELEMETRY_STALE,
                        message = "Telemetria lipsă de peste 2 s; RTH.",
                    ),
                )
            }
            return true
        }
        if (staleMs >= config.telemetryStaleHoverMs) {
            if (!staleHoverTriggered) {
                staleHoverTriggered = true
                journal.record(
                    JournalEvent(
                        type = RunEventType.ERROR,
                        timestampMs = nowMs,
                        details =
                            mapOf(
                                "code" to "telemetry_stale_hover",
                                "stale_ms" to staleMs.toString(),
                            ),
                    ),
                )
                controller.disableVirtualStick()
                directiveHandler?.invoke(
                    SafetyDirective.Pause(
                        rule = SafetyRule.TELEMETRY_STALE,
                        message = "Telemetria lipsă de peste 1 s; hover.",
                    ),
                )
            }
            return true
        }
        staleHoverTriggered = false
        staleRthTriggered = false
        return false
    }

    private suspend fun handleBattery(
        nowMs: Long,
        telemetry: Telemetry,
    ): Boolean {
        if (batteryLatched) {
            if (telemetry.batteryPct > minBatteryThresholdPct + BATTERY_RESET_HYSTERESIS_PCT) {
                batteryLatched = false
            } else {
                controller.disableVirtualStick()
                return true
            }
        }
        if (telemetry.batteryPct > minBatteryThresholdPct) {
            return false
        }
        batteryLatched = true
        val resumePoint = progressProvider()
        controller.disableVirtualStick()
        controller.returnToHome()
        directiveHandler?.invoke(
            SafetyDirective.BatterySwap(
                rule = SafetyRule.BATTERY_LOW,
                message =
                    "Bateria a scăzut la ${formatOneDecimal(telemetry.batteryPct)}% " +
                        "(prag ${formatOneDecimal(minBatteryThresholdPct)}%); RTH cu reluare.",
                resumePointIndex = resumePoint,
            ),
        )
        journal.record(
            JournalEvent(
                type = RunEventType.BATTERY_SWAP_REQUIRED,
                timestampMs = nowMs,
                pointIndex = resumePoint,
                details =
                    mapOf(
                        "resume_point" to (resumePoint?.toString() ?: ""),
                        "battery_pct" to telemetry.batteryPct.toString(),
                        "source" to "safety_monitor",
                    ),
            ),
        )
        return true
    }

    private suspend fun handleGeofence(
        nowMs: Long,
        telemetry: Telemetry,
    ): Boolean {
        val status =
            GeofenceMath.status(
                latitude = telemetry.latitude,
                longitude = telemetry.longitude,
                polygon = mission.geofence,
            )
        val breach = !status.inside || status.distanceToBoundaryM <= config.geofenceBufferM
        if (!breach) {
            geofenceBreachLatched = false
            geofenceBreachStartedAtMs = null
            geofenceRthTriggered = false
            return false
        }
        if (!geofenceBreachLatched) {
            geofenceBreachLatched = true
            geofenceBreachStartedAtMs = nowMs
            geofenceRthTriggered = false
            journal.record(
                JournalEvent(
                    type = RunEventType.GEOFENCE_BREACH,
                    timestampMs = nowMs,
                    details =
                        mapOf(
                            "inside" to status.inside.toString(),
                            "distance_m" to status.distanceToBoundaryM.toString(),
                            "buffer_m" to config.geofenceBufferM.toString(),
                        ),
                ),
            )
            controller.disableVirtualStick()
            directiveHandler?.invoke(
                SafetyDirective.Pause(
                    rule = SafetyRule.GEOFENCE_BREACH,
                    message = "Drona a ieșit din geofence sau a intrat în banda tampon; pauză.",
                ),
            )
        }
        controller.disableVirtualStick()
        val breachSince = geofenceBreachStartedAtMs
        if (!geofenceRthTriggered &&
            breachSince != null &&
            nowMs - breachSince >= config.geofenceRthDelayMs
        ) {
            geofenceRthTriggered = true
            controller.returnToHome()
            directiveHandler?.invoke(
                SafetyDirective.Rth(
                    rule = SafetyRule.GEOFENCE_BREACH,
                    message = "Au trecut 10 s fără intervenția pilotului după ieșirea din geofence; RTH.",
                    resumePointIndex = progressProvider(),
                ),
            )
        }
        return true
    }

    private suspend fun handleDistance(
        nowMs: Long,
        telemetry: Telemetry,
    ): Boolean {
        if (!telemetry.homeRecorded) {
            distanceLatched = false
            return false
        }
        val distance =
            GeofenceMath.horizontalDistanceMeters(
                latitude1 = telemetry.latitude,
                longitude1 = telemetry.longitude,
                latitude2 = telemetry.homeLatitude,
                longitude2 = telemetry.homeLongitude,
            )
        if (distance <= maxDistanceLimitM) {
            distanceLatched = false
            return false
        }
        if (!distanceLatched) {
            distanceLatched = true
            journal.record(
                JournalEvent(
                    type = RunEventType.ERROR,
                    timestampMs = nowMs,
                    details =
                        mapOf(
                            "code" to "distance_exceeded",
                            "distance_m" to distance.toString(),
                            "limit_m" to maxDistanceLimitM.toString(),
                        ),
                ),
            )
            controller.disableVirtualStick()
            directiveHandler?.invoke(
                SafetyDirective.Pause(
                    rule = SafetyRule.DISTANCE_EXCEEDED,
                    message =
                        "Distanța față de Home (${formatOneDecimal(distance)} m) depășește limita " +
                            "(${formatOneDecimal(maxDistanceLimitM)} m); pauză.",
                ),
            )
        }
        controller.disableVirtualStick()
        return true
    }

    private suspend fun handleAltitude(
        nowMs: Long,
        telemetry: Telemetry,
    ) {
        if (telemetry.altitudeRelativeM <= maxAltitudeLimitM + config.altitudeToleranceM) {
            if (telemetry.altitudeRelativeM <= maxAltitudeLimitM) {
                altitudeLatched = false
            }
            return
        }
        if (!altitudeLatched) {
            altitudeLatched = true
            journal.record(
                JournalEvent(
                    type = RunEventType.ERROR,
                    timestampMs = nowMs,
                    details =
                        mapOf(
                            "code" to "altitude_exceeded",
                            "altitude_m" to telemetry.altitudeRelativeM.toString(),
                            "limit_m" to maxAltitudeLimitM.toString(),
                        ),
                ),
            )
            directiveHandler?.invoke(
                SafetyDirective.Descend(
                    rule = SafetyRule.ALTITUDE_EXCEEDED,
                    message =
                        "Altitudinea ${formatOneDecimal(telemetry.altitudeRelativeM)} m depășește " +
                            "limita ${formatOneDecimal(maxAltitudeLimitM)} m; coborâre.",
                    targetAltitudeM = maxAltitudeLimitM,
                ),
            )
        }
        if (!telemetry.isReturningHome && !telemetry.isLanding && !telemetry.isSignalLost) {
            if (!telemetry.isVirtualStickEnabled) {
                controller.enableVirtualStick()
            }
            controller.sendVelocity(VelocityCommand(downMs = config.descentSpeedMs))
        }
    }

    private fun formatOneDecimal(value: Double): String = String.format(Locale.US, "%.1f", value)

    private object HardwareLimits {
        const val MAX_ALTITUDE_M = 120.0
    }

    private companion object {
        const val BATTERY_RESET_HYSTERESIS_PCT = 5.0
    }
}
