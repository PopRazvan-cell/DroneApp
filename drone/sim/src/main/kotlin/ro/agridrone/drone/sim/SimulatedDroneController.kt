@file:Suppress(
    "ComplexCondition",
    "CyclomaticComplexMethod",
    "LargeClass",
    "LongMethod",
    "MagicNumber",
    "NestedBlockDepth",
    "ReturnCount",
    "TooManyFunctions",
)

package ro.agridrone.drone.sim

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import ro.agridrone.drone.api.DroneClock
import ro.agridrone.drone.api.DroneController
import ro.agridrone.drone.api.DroneEvent
import ro.agridrone.drone.api.DroneException
import ro.agridrone.drone.api.DroneInfo
import ro.agridrone.drone.api.NotConnectedException
import ro.agridrone.drone.api.PhotoInfo
import ro.agridrone.drone.api.PhotoRefusedException
import ro.agridrone.drone.api.Telemetry
import ro.agridrone.drone.api.VelocityCommand
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

class SimulatedDroneController(
    private val clock: DroneClock = SystemDroneClock(),
    private val config: SimulatorConfig = SimulatorConfig(),
    faults: SimulatorFaults = SimulatorFaults(),
) : DroneController,
    AutoCloseable {
    private val lock = Any()
    private val seed = faults.seed
    private val random = Random(seed)
    private val gustPhaseRad = random.nextDouble(0.0, TWO_PI)
    private val gustAngleRad = random.nextDouble(0.0, TWO_PI)
    private val startClockMs = clock.nowMs()
    private val testClock = clock as? TestClock

    private val _telemetry =
        MutableStateFlow(
            Telemetry(
                timestampMs = startClockMs,
                latitude = config.homeLatitude,
                longitude = config.homeLongitude,
                homeLatitude = config.homeLatitude,
                homeLongitude = config.homeLongitude,
                batteryPct = config.initialBatteryPct.coerceIn(MIN_BATTERY_PCT, MAX_BATTERY_PCT),
            ),
        )
    override val telemetry: StateFlow<Telemetry> = _telemetry.asStateFlow()

    private val _events = MutableSharedFlow<DroneEvent>(extraBufferCapacity = EVENT_BUFFER_CAPACITY)
    override val events: SharedFlow<DroneEvent> = _events.asSharedFlow()

    private val recordedEvents = mutableListOf<DroneEvent>()
    private val track = mutableListOf<TrackPoint>()

    private val tickerScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var tickerJob: Job? = null
    private var clockListener: ((Long) -> Unit)? = null

    @Volatile
    private var closed = false
    private var telemetryFrozen = false

    private var connected = false
    private var flying = false
    private var virtualStickEnabled = false
    private var returningHome = false
    private var landing = false
    private var signalLost = false
    private var gimbalPitchDeg = 0f
    private var headingDeg = 0.0
    private var northM = 0.0
    private var eastM = 0.0
    private var altitudeM = 0.0
    private var velocityNorthMs = 0.0
    private var velocityEastMs = 0.0
    private var velocityDownMs = 0.0
    private var command = VelocityCommand.ZERO
    private var batteryPct = config.initialBatteryPct.coerceIn(MIN_BATTERY_PCT, MAX_BATTERY_PCT)
    private var photoSequence = 0
    private var lastPhotoRequestMs: Long? = null
    private var photoRefusalsRemaining = faults.photoRefusals.coerceAtLeast(0)
    private var lowBatteryEmitted = false

    private var windNorthMs = faults.constantWindNorthMs
    private var windEastMs = faults.constantWindEastMs
    private var gustAmplitudeMs = faults.gustAmplitudeMs.coerceAtLeast(0.0)
    private var gustPeriodMs = faults.gustPeriodMs.coerceAtLeast(1L)
    private var gpsNoiseMeters = faults.gpsNoiseMeters.coerceAtLeast(0.0)
    private var gpsNoiseNorthM = 0.0
    private var gpsNoiseEastM = 0.0

    private val scheduledSignalLossAtMs = faults.signalLossAtMs
    private val scheduledSignalLossDurationMs = faults.signalLossDurationMs
    private val scheduledBatteryDropAtMs = faults.batteryDropAtMs
    private val scheduledBatteryDropToPct = faults.batteryDropToPct
    private val scheduledPilotOverrideAtMs = faults.pilotOverrideAtMs
    private var signalLossTriggered = false
    private var signalRestoreTriggered = false
    private var batteryDropTriggered = false
    private var pilotOverrideTriggered = false
    private var lastTrackSampleMs = startClockMs

    init {
        val currentTestClock = testClock
        if (currentTestClock != null) {
            val listener: (Long) -> Unit = { deltaMs -> tick(deltaMs) }
            currentTestClock.addAdvanceListener(listener)
            clockListener = listener
        }
    }

    fun advanceBy(deltaMs: Long) {
        require(deltaMs >= 0L) { "deltaMs trebuie să fie >= 0" }
        val currentTestClock = testClock
        if (currentTestClock != null) {
            currentTestClock.advanceBy(deltaMs)
            return
        }
        var remaining = deltaMs
        while (remaining > 0L) {
            val step = minOf(remaining, TestClock.STEP_MS)
            tick(step)
            remaining -= step
        }
    }

    override suspend fun connect(): Result<DroneInfo> =
        synchronized(lock) {
            connected = true
            signalLost = false
            ensureTickerRunning()
            val now = clock.nowMs()
            if (track.isEmpty()) {
                recordTrack(now)
            }
            publishTelemetry(now)
            Result.success(droneInfo())
        }

    override suspend fun takeOff(): Result<Unit> =
        synchronized(lock) {
            if (!connected) {
                return@synchronized Result.failure(NotConnectedException())
            }
            if (signalLost) {
                return@synchronized Result.failure(DroneException("Semnalul RC este pierdut."))
            }
            if (flying) {
                return@synchronized Result.failure(DroneException("Drona este deja în zbor."))
            }
            val now = clock.nowMs()
            flying = true
            landing = false
            returningHome = false
            altitudeM = 0.0
            velocityNorthMs = 0.0
            velocityEastMs = 0.0
            velocityDownMs = 0.0
            recordTrack(now)
            publishTelemetry(now)
            Result.success(Unit)
        }

    override suspend fun land(): Result<Unit> =
        synchronized(lock) {
            if (!connected) {
                return@synchronized Result.failure(NotConnectedException())
            }
            if (!flying) {
                return@synchronized Result.success(Unit)
            }
            val now = clock.nowMs()
            landing = true
            returningHome = false
            virtualStickEnabled = false
            command = VelocityCommand.ZERO
            if (altitudeM <= LANDED_ALTITUDE_M) {
                finishLanded(now)
            }
            publishTelemetry(now)
            Result.success(Unit)
        }

    override suspend fun returnToHome(): Result<Unit> =
        synchronized(lock) {
            if (!connected) {
                return@synchronized Result.failure(NotConnectedException())
            }
            if (!flying) {
                return@synchronized Result.success(Unit)
            }
            val now = clock.nowMs()
            startReturnToHome(automatic = false, nowMs = now)
            publishTelemetry(now)
            Result.success(Unit)
        }

    override suspend fun enableVirtualStick(): Result<Unit> =
        synchronized(lock) {
            if (!connected) {
                return@synchronized Result.failure(NotConnectedException())
            }
            if (signalLost) {
                return@synchronized Result.failure(DroneException("Semnalul RC este pierdut."))
            }
            if (returningHome || landing) {
                return@synchronized Result.failure(DroneException("RTH sau aterizarea este activă."))
            }
            virtualStickEnabled = true
            command = VelocityCommand.ZERO
            publishTelemetry(clock.nowMs())
            Result.success(Unit)
        }

    override suspend fun disableVirtualStick(): Result<Unit> =
        synchronized(lock) {
            if (!connected) {
                return@synchronized Result.failure(NotConnectedException())
            }
            val now = clock.nowMs()
            virtualStickEnabled = false
            command = VelocityCommand.ZERO
            publishTelemetry(now)
            Result.success(Unit)
        }

    override fun sendVelocity(cmd: VelocityCommand) {
        synchronized(lock) {
            if (!connected || !flying || signalLost || returningHome || landing || !virtualStickEnabled) {
                return
            }
            if (!cmd.northMs.isFinite() ||
                !cmd.eastMs.isFinite() ||
                !cmd.downMs.isFinite() ||
                !cmd.yawRateDegS.isFinite()
            ) {
                return
            }
            command = cmd
        }
    }

    override suspend fun setGimbalPitch(deg: Float): Result<Unit> =
        synchronized(lock) {
            if (!connected) {
                return@synchronized Result.failure(NotConnectedException())
            }
            gimbalPitchDeg = deg.coerceIn(MIN_GIMBAL_PITCH_DEG, MAX_GIMBAL_PITCH_DEG)
            publishTelemetry(clock.nowMs())
            Result.success(Unit)
        }

    override suspend fun shootPhoto(): Result<PhotoInfo> {
        val requestTimeMs = clock.nowMs()
        synchronized(lock) {
            if (!connected) {
                return Result.failure(NotConnectedException())
            }
            if (photoRefusalsRemaining > 0) {
                photoRefusalsRemaining -= 1
                val reason = "Camera a refuzat poza (defect injectat)."
                emitEvent(DroneEvent.PhotoRefused(reason, requestTimeMs))
                return Result.failure(PhotoRefusedException(reason))
            }
            val previousRequestMs = lastPhotoRequestMs
            if (previousRequestMs != null && requestTimeMs - previousRequestMs < config.minPhotoIntervalMs) {
                val reason =
                    "Intervalul minim între poze este de " +
                        "${config.minPhotoIntervalMs / MILLIS_PER_SECOND}s."
                emitEvent(DroneEvent.PhotoRefused(reason, requestTimeMs))
                return Result.failure(PhotoRefusedException(reason))
            }
            lastPhotoRequestMs = requestTimeMs
        }

        if (config.photoLatencyMs > 0L) {
            val currentTestClock = testClock
            if (currentTestClock != null) {
                currentTestClock.advanceBy(config.photoLatencyMs)
            } else {
                delay(config.photoLatencyMs)
            }
        }

        return synchronized(lock) {
            if (!connected) {
                return@synchronized Result.failure(NotConnectedException())
            }
            val now = clock.nowMs()
            photoSequence += 1
            val photo =
                PhotoInfo(
                    sequenceNumber = photoSequence,
                    fileName = String.format(Locale.US, "DJI_%04d.JPG", photoSequence),
                    timestampMs = now,
                    latitude = latitudeFor(northM),
                    longitude = longitudeFor(eastM),
                    altitudeRelativeM = altitudeM,
                )
            emitEvent(DroneEvent.PhotoTaken(photo))
            Result.success(photo)
        }
    }

    fun setWind(
        northMs: Double,
        eastMs: Double,
        gustAmplitudeMs: Double = 0.0,
        gustPeriodMs: Long = DEFAULT_GUST_PERIOD_MS,
    ) {
        synchronized(lock) {
            windNorthMs = northMs
            windEastMs = eastMs
            this.gustAmplitudeMs = gustAmplitudeMs.coerceAtLeast(0.0)
            this.gustPeriodMs = gustPeriodMs.coerceAtLeast(1L)
        }
    }

    fun setGpsNoise(meters: Double) {
        synchronized(lock) {
            gpsNoiseMeters = meters.coerceAtLeast(0.0)
            if (gpsNoiseMeters == 0.0) {
                gpsNoiseNorthM = 0.0
                gpsNoiseEastM = 0.0
            }
            publishTelemetry(clock.nowMs())
        }
    }

    fun injectSignalLoss(lost: Boolean = true) {
        synchronized(lock) {
            val now = clock.nowMs()
            applySignalLoss(lost = lost, nowMs = now)
            publishTelemetry(now)
        }
    }

    fun injectBatteryDrop(toPct: Double) {
        synchronized(lock) {
            val now = clock.nowMs()
            applyBatteryDrop(toPct = toPct, nowMs = now)
            publishTelemetry(now)
        }
    }

    fun replaceBattery(pct: Double = 100.0) {
        synchronized(lock) {
            batteryPct = pct.coerceIn(MIN_BATTERY_PCT, MAX_BATTERY_PCT)
            lowBatteryEmitted = false
            publishTelemetry(clock.nowMs())
        }
    }

    fun setTelemetryFrozen(frozen: Boolean = true) {
        synchronized(lock) {
            telemetryFrozen = frozen
            if (!frozen) {
                publishTelemetry(clock.nowMs())
            }
        }
    }

    fun injectPilotOverride(reason: String = "Pilot override") {
        synchronized(lock) {
            val now = clock.nowMs()
            applyPilotOverride(reason = reason, nowMs = now)
            publishTelemetry(now)
        }
    }

    fun injectPhotoRefusals(count: Int = 1) {
        synchronized(lock) {
            photoRefusalsRemaining += count.coerceAtLeast(0)
        }
    }

    fun eventHistory(): List<DroneEvent> = synchronized(lock) { recordedEvents.toList() }

    fun trackPoints(): List<TrackPoint> = synchronized(lock) { track.toList() }

    fun exportTrackGeoJson(): String =
        synchronized(lock) {
            val positions =
                track.map { point ->
                    JsonArray(
                        listOf(
                            JsonPrimitive(point.longitude),
                            JsonPrimitive(point.latitude),
                            JsonPrimitive(point.altitudeRelativeM),
                        ),
                    )
                }
            val coordinates =
                when {
                    positions.size >= MIN_TRACK_POINTS -> positions
                    positions.size == 1 -> listOf(positions[0], positions[0])
                    else -> emptyList()
                }
            val properties =
                JsonObject(
                    mapOf(
                        "simulated" to JsonPrimitive(true),
                        "seed" to JsonPrimitive(seed),
                        "point_count" to JsonPrimitive(track.size),
                    ),
                )
            val geometry =
                JsonObject(
                    mapOf(
                        "type" to JsonPrimitive("LineString"),
                        "coordinates" to JsonArray(coordinates),
                    ),
                )
            JsonObject(
                mapOf(
                    "type" to JsonPrimitive("Feature"),
                    "properties" to properties,
                    "geometry" to geometry,
                ),
            ).toString()
        }

    override fun close() {
        closed = true
        tickerJob?.cancel()
        tickerScope.cancel()
        val currentTestClock = testClock
        val listener = clockListener
        if (currentTestClock != null && listener != null) {
            currentTestClock.removeAdvanceListener(listener)
        }
        clockListener = null
    }

    private fun tick(dtMs: Long) {
        if (dtMs <= 0L) {
            return
        }
        val now = clock.nowMs()
        synchronized(lock) {
            if (!connected) {
                return
            }
            applyScheduledFaults(now)
            val dtSeconds = dtMs / MILLIS_PER_SECOND
            if (flying) {
                integrateFlight(dtSeconds, now)
            } else {
                velocityNorthMs = 0.0
                velocityEastMs = 0.0
                velocityDownMs = 0.0
            }
            updateGpsNoise()
            drainBattery(dtSeconds)
            handleLowBattery(now)
            if (now - lastTrackSampleMs >= TRACK_SAMPLE_MS) {
                recordTrack(now)
            }
            publishTelemetry(now)
        }
    }

    private fun applyScheduledFaults(nowMs: Long) {
        val elapsedMs = nowMs - startClockMs
        val lossAtMs = scheduledSignalLossAtMs
        if (!signalLossTriggered && lossAtMs != null && elapsedMs >= lossAtMs) {
            signalLossTriggered = true
            applySignalLoss(lost = true, nowMs = nowMs)
        }
        val durationMs = scheduledSignalLossDurationMs
        if (!signalRestoreTriggered &&
            lossAtMs != null &&
            durationMs != null &&
            signalLost &&
            elapsedMs >= lossAtMs + durationMs
        ) {
            signalRestoreTriggered = true
            applySignalLoss(lost = false, nowMs = nowMs)
        }
        val dropAtMs = scheduledBatteryDropAtMs
        if (!batteryDropTriggered && dropAtMs != null && elapsedMs >= dropAtMs) {
            batteryDropTriggered = true
            scheduledBatteryDropToPct?.let { applyBatteryDrop(it, nowMs) }
        }
        val overrideAtMs = scheduledPilotOverrideAtMs
        if (!pilotOverrideTriggered && overrideAtMs != null && elapsedMs >= overrideAtMs) {
            pilotOverrideTriggered = true
            applyPilotOverride("Pilot override programat", nowMs)
        }
    }

    private fun applySignalLoss(
        lost: Boolean,
        nowMs: Long,
    ) {
        if (lost) {
            if (signalLost) {
                return
            }
            signalLost = true
            virtualStickEnabled = false
            command = VelocityCommand.ZERO
            emitEvent(DroneEvent.SignalLost(nowMs))
            if (flying && !returningHome && !landing) {
                startReturnToHome(automatic = true, nowMs = nowMs)
            }
        } else {
            if (!signalLost) {
                return
            }
            signalLost = false
            emitEvent(DroneEvent.SignalRestored(nowMs))
        }
    }

    private fun applyBatteryDrop(
        toPct: Double,
        nowMs: Long,
    ) {
        batteryPct = minOf(batteryPct, toPct.coerceIn(MIN_BATTERY_PCT, MAX_BATTERY_PCT))
        handleLowBattery(nowMs)
    }

    private fun applyPilotOverride(
        reason: String,
        nowMs: Long,
    ) {
        virtualStickEnabled = false
        command = VelocityCommand.ZERO
        returningHome = false
        landing = false
        emitEvent(DroneEvent.PilotOverride(reason, nowMs))
    }

    private fun handleLowBattery(nowMs: Long) {
        if (!lowBatteryEmitted && batteryPct <= config.lowBatteryThresholdPct) {
            lowBatteryEmitted = true
            emitEvent(DroneEvent.LowBattery(batteryPct, config.lowBatteryThresholdPct, nowMs))
            if (flying && !returningHome && !landing) {
                startReturnToHome(automatic = true, nowMs = nowMs)
            }
        }
    }

    private fun startReturnToHome(
        automatic: Boolean,
        nowMs: Long,
    ) {
        val alreadyReturning = returningHome
        returningHome = true
        landing = false
        virtualStickEnabled = false
        command = VelocityCommand.ZERO
        if (!alreadyReturning) {
            emitEvent(DroneEvent.ReturnToHomeStarted(automatic, nowMs))
        }
    }

    private fun integrateFlight(
        dtSeconds: Double,
        nowMs: Long,
    ) {
        val elapsedMs = (nowMs - startClockMs).toDouble()
        val gust =
            if (gustAmplitudeMs > 0.0) {
                gustAmplitudeMs *
                    sin(TWO_PI * elapsedMs / gustPeriodMs.toDouble() + gustPhaseRad)
            } else {
                0.0
            }
        val windNorth = windNorthMs + gust * cos(gustAngleRad)
        val windEast = windEastMs + gust * sin(gustAngleRad)

        val desired =
            when {
                returningHome -> {
                    val distance = hypot(eastM, northM)
                    if (distance > RTH_ARRIVAL_RADIUS_M) {
                        VelocityCommand(
                            northMs = -northM / distance * config.returnToHomeHorizontalSpeedMs,
                            eastMs = -eastM / distance * config.returnToHomeHorizontalSpeedMs,
                        )
                    } else {
                        VelocityCommand(downMs = config.returnToHomeDescentSpeedMs)
                    }
                }
                landing -> VelocityCommand(downMs = config.landingSpeedMs)
                virtualStickEnabled && !signalLost -> {
                    val commandHorizontal = hypot(command.northMs, command.eastMs)
                    val scale =
                        if (commandHorizontal > config.maxHorizontalSpeedMs && commandHorizontal > 0.0) {
                            config.maxHorizontalSpeedMs / commandHorizontal
                        } else {
                            1.0
                        }
                    VelocityCommand(
                        northMs = command.northMs * scale + windNorth,
                        eastMs = command.eastMs * scale + windEast,
                        downMs = command.downMs.coerceIn(-config.maxVerticalSpeedMs, config.maxVerticalSpeedMs),
                        yawRateDegS = command.yawRateDegS.coerceIn(-MAX_YAW_RATE_DEG_S, MAX_YAW_RATE_DEG_S),
                    )
                }
                else -> VelocityCommand(northMs = windNorth, eastMs = windEast)
            }

        val alpha = 1.0 - exp(-dtSeconds / config.velocityTimeConstantS)
        var nextVn = velocityNorthMs + (desired.northMs - velocityNorthMs) * alpha
        var nextVe = velocityEastMs + (desired.eastMs - velocityEastMs) * alpha
        var nextVd = velocityDownMs + (desired.downMs - velocityDownMs) * alpha

        val deltaVn = nextVn - velocityNorthMs
        val deltaVe = nextVe - velocityEastMs
        val deltaVd = nextVd - velocityDownMs
        val deltaSpeed = sqrt(deltaVn * deltaVn + deltaVe * deltaVe + deltaVd * deltaVd)
        val maxDeltaSpeed = config.maxAccelerationMs2 * dtSeconds
        if (deltaSpeed > maxDeltaSpeed && deltaSpeed > 0.0) {
            val scale = maxDeltaSpeed / deltaSpeed
            nextVn = velocityNorthMs + deltaVn * scale
            nextVe = velocityEastMs + deltaVe * scale
            nextVd = velocityDownMs + deltaVd * scale
        }

        val horizontalSpeed = hypot(nextVn, nextVe)
        if (horizontalSpeed > config.maxHorizontalSpeedMs && horizontalSpeed > 0.0) {
            val scale = config.maxHorizontalSpeedMs / horizontalSpeed
            nextVn *= scale
            nextVe *= scale
        }
        nextVd = nextVd.coerceIn(-config.maxVerticalSpeedMs, config.maxVerticalSpeedMs)

        velocityNorthMs = nextVn
        velocityEastMs = nextVe
        velocityDownMs = nextVd
        northM += velocityNorthMs * dtSeconds
        eastM += velocityEastMs * dtSeconds
        altitudeM -= velocityDownMs * dtSeconds
        if (altitudeM < 0.0) {
            altitudeM = 0.0
            if (velocityDownMs > 0.0) {
                velocityDownMs = 0.0
            }
        }
        if (desired.yawRateDegS != 0.0 && virtualStickEnabled && !signalLost) {
            headingDeg = normalizeDegrees(headingDeg + desired.yawRateDegS * dtSeconds)
        }
        if ((returningHome || landing) && altitudeM <= LANDED_ALTITUDE_M) {
            finishLanded(nowMs)
        }
    }

    private fun finishLanded(nowMs: Long) {
        if (!flying) {
            return
        }
        flying = false
        landing = false
        returningHome = false
        altitudeM = 0.0
        velocityNorthMs = 0.0
        velocityEastMs = 0.0
        velocityDownMs = 0.0
        command = VelocityCommand.ZERO
        virtualStickEnabled = false
        recordTrack(nowMs)
        emitEvent(DroneEvent.Landed(nowMs))
    }

    private fun updateGpsNoise() {
        if (gpsNoiseMeters > 0.0) {
            gpsNoiseNorthM = random.nextDouble(-gpsNoiseMeters, gpsNoiseMeters)
            gpsNoiseEastM = random.nextDouble(-gpsNoiseMeters, gpsNoiseMeters)
        } else {
            gpsNoiseNorthM = 0.0
            gpsNoiseEastM = 0.0
        }
    }

    private fun drainBattery(dtSeconds: Double) {
        val horizontalSpeed = hypot(velocityNorthMs, velocityEastMs)
        val drainRate =
            config.batteryDrainBasePctPerSecond +
                horizontalSpeed * config.batteryDrainPerMpsPctPerSecond
        batteryPct = (batteryPct - drainRate * dtSeconds).coerceIn(MIN_BATTERY_PCT, MAX_BATTERY_PCT)
    }

    private fun recordTrack(nowMs: Long) {
        track +=
            TrackPoint(
                timestampMs = nowMs,
                latitude = latitudeFor(northM),
                longitude = longitudeFor(eastM),
                altitudeRelativeM = altitudeM,
            )
        lastTrackSampleMs = nowMs
    }

    private fun publishTelemetry(nowMs: Long) {
        if (telemetryFrozen) {
            return
        }
        _telemetry.value = buildTelemetry(nowMs)
    }

    private fun buildTelemetry(nowMs: Long): Telemetry {
        val drainRate =
            config.batteryDrainBasePctPerSecond +
                hypot(velocityNorthMs, velocityEastMs) * config.batteryDrainPerMpsPctPerSecond
        val remainingFlightTimeS =
            if (drainRate > MIN_DRAIN_RATE_PCT_PER_SECOND) {
                (batteryPct / drainRate).toInt().coerceAtLeast(0)
            } else {
                0
            }
        val voltageMv =
            (BATTERY_EMPTY_MV + (BATTERY_FULL_MV - BATTERY_EMPTY_MV) * batteryPct / MAX_BATTERY_PCT)
                .roundToInt()
        return Telemetry(
            timestampMs = nowMs,
            latitude = latitudeFor(northM + gpsNoiseNorthM),
            longitude = longitudeFor(eastM + gpsNoiseEastM),
            altitudeRelativeM = altitudeM,
            velocityNorthMs = velocityNorthMs,
            velocityEastMs = velocityEastMs,
            velocityDownMs = velocityDownMs,
            headingDeg = headingDeg,
            batteryPct = batteryPct,
            batteryVoltageMv = voltageMv,
            estimatedRemainingFlightTimeS = remainingFlightTimeS,
            gpsSatellites = if (connected) config.gpsSatellites else 0,
            homeLatitude = config.homeLatitude,
            homeLongitude = config.homeLongitude,
            homeRecorded = connected,
            rcSignalPct = if (!connected || signalLost) 0 else config.rcSignalPct,
            isSignalLost = signalLost,
            isConnected = connected && !signalLost,
            isFlying = flying,
            isVirtualStickEnabled = virtualStickEnabled,
            isReturningHome = returningHome,
            isLanding = landing,
            gimbalPitchDeg = gimbalPitchDeg,
        )
    }

    private fun emitEvent(event: DroneEvent) {
        recordedEvents += event
        _events.tryEmit(event)
    }

    private fun latitudeFor(north: Double): Double = config.homeLatitude + north / METERS_PER_DEGREE_LAT

    private fun longitudeFor(east: Double): Double {
        val metersPerDegreeLon =
            METERS_PER_DEGREE_LAT *
                cos(Math.toRadians(config.homeLatitude)).coerceAtLeast(MIN_COS_LATITUDE)
        return config.homeLongitude + east / metersPerDegreeLon
    }

    private fun normalizeDegrees(degrees: Double): Double {
        val wrapped = degrees % FULL_CIRCLE_DEG
        return if (wrapped < 0.0) wrapped + FULL_CIRCLE_DEG else wrapped
    }

    private fun ensureTickerRunning() {
        if (testClock != null || closed || tickerJob?.isActive == true) {
            return
        }
        tickerJob =
            tickerScope.launch {
                while (isActive && !closed) {
                    delay(TestClock.STEP_MS)
                    tick(TestClock.STEP_MS)
                }
            }
    }

    private fun droneInfo(): DroneInfo =
        DroneInfo(
            model = "Simulated DJI Mini 2",
            firmwareVersion = "sim-1.0",
            serialNumber = "SIM-$seed",
            homeLatitude = config.homeLatitude,
            homeLongitude = config.homeLongitude,
            simulated = true,
        )

    private companion object {
        const val TWO_PI = PI * 2.0
        const val METERS_PER_DEGREE_LAT = 111_320.0
        const val MIN_COS_LATITUDE = 1e-6
        const val FULL_CIRCLE_DEG = 360.0
        const val MIN_BATTERY_PCT = 0.0
        const val MAX_BATTERY_PCT = 100.0
        const val BATTERY_EMPTY_MV = 6_800
        const val BATTERY_FULL_MV = 8_400
        const val MIN_DRAIN_RATE_PCT_PER_SECOND = 1e-9
        const val MIN_GIMBAL_PITCH_DEG = -90f
        const val MAX_GIMBAL_PITCH_DEG = 30f
        const val MAX_YAW_RATE_DEG_S = 100.0
        const val RTH_ARRIVAL_RADIUS_M = 0.5
        const val LANDED_ALTITUDE_M = 0.05
        const val TRACK_SAMPLE_MS = 500L
        const val EVENT_BUFFER_CAPACITY = 256
        const val MIN_TRACK_POINTS = 2
        const val MILLIS_PER_SECOND = 1_000.0
        const val DEFAULT_GUST_PERIOD_MS = 5_000L
    }
}
