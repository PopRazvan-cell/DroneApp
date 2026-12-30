package ro.agridrone.drone.dji

import dji.common.battery.BatteryState
import dji.common.flightcontroller.BatteryThresholdBehavior
import dji.common.flightcontroller.FlightControllerState
import dji.common.flightcontroller.FlightMode
import dji.common.flightcontroller.FlightWindWarning
import dji.common.flightcontroller.GoHomeExecutionState

/**
 * Interfață normalizată peste FlightControllerState, ca maparea să poată fi
 * testată pe JVM cu obiecte simulate prin MockK. Adaptorul DJI este subțire.
 */
interface DjiFlightStateSource {
    val latitude: Double?
    val longitude: Double?
    val altitudeM: Float?
    val homeLatitude: Double?
    val homeLongitude: Double?
    val homeLocationSet: Boolean
    val velocityX: Float
    val velocityY: Float
    val velocityZ: Float
    val remainingFlightTimeS: Int?
    val satelliteCount: Int
    val aircraftHeadDirection: Int
    val isFlying: Boolean
    val isReturningHome: Boolean
    val isLandingMode: Boolean
    val hasMaxAltitudeWarning: Boolean
    val hasMaxDistanceWarning: Boolean
    val hasWindWarning: Boolean
    val isImuPreheating: Boolean
    val isLandingConfirmationNeeded: Boolean
    val isLowerThanBatteryWarningThreshold: Boolean
    val isLowerThanSeriousBatteryWarningThreshold: Boolean
    val batteryThresholdGoHomeOrLand: Boolean
}

interface DjiBatteryStateSource {
    val chargeRemainingInPercent: Int
    val voltage: Int
}

class DjiSdkFlightStateSource(
    private val state: FlightControllerState,
) : DjiFlightStateSource {
    override val latitude: Double?
        get() = state.aircraftLocation?.latitude
    override val longitude: Double?
        get() = state.aircraftLocation?.longitude
    override val altitudeM: Float?
        get() = state.aircraftLocation?.altitude
    override val homeLatitude: Double?
        get() = state.homeLocation?.latitude
    override val homeLongitude: Double?
        get() = state.homeLocation?.longitude
    override val homeLocationSet: Boolean
        get() = state.isHomeLocationSet
    override val velocityX: Float
        get() = state.velocityX
    override val velocityY: Float
        get() = state.velocityY
    override val velocityZ: Float
        get() = state.velocityZ
    override val remainingFlightTimeS: Int?
        get() = state.goHomeAssessment?.remainingFlightTime
    override val satelliteCount: Int
        get() = state.satelliteCount
    override val aircraftHeadDirection: Int
        get() = state.aircraftHeadDirection
    override val isFlying: Boolean
        get() = state.isFlying
    override val isReturningHome: Boolean
        get() =
            state.isGoingHome ||
                (
                    state.goHomeExecutionState != null &&
                        state.goHomeExecutionState != GoHomeExecutionState.NOT_EXECUTING &&
                        state.goHomeExecutionState != GoHomeExecutionState.UNKNOWN
                )
    override val isLandingMode: Boolean
        get() =
            state.flightMode == FlightMode.AUTO_LANDING ||
                state.flightMode == FlightMode.CONFIRM_LANDING ||
                state.flightMode == FlightMode.ATTI_LANDING
    override val hasMaxAltitudeWarning: Boolean
        get() = state.hasReachedMaxFlightHeight()
    override val hasMaxDistanceWarning: Boolean
        get() = state.hasReachedMaxFlightRadius()
    override val hasWindWarning: Boolean
        get() =
            state.flightWindWarning == FlightWindWarning.LEVEL_1 ||
                state.flightWindWarning == FlightWindWarning.LEVEL_2
    override val isImuPreheating: Boolean
        get() = state.isIMUPreheating
    override val isLandingConfirmationNeeded: Boolean
        get() = state.isLandingConfirmationNeeded
    override val isLowerThanBatteryWarningThreshold: Boolean
        get() = state.isLowerThanBatteryWarningThreshold
    override val isLowerThanSeriousBatteryWarningThreshold: Boolean
        get() = state.isLowerThanSeriousBatteryWarningThreshold
    override val batteryThresholdGoHomeOrLand: Boolean
        get() =
            state.batteryThresholdBehavior == BatteryThresholdBehavior.GO_HOME ||
                state.batteryThresholdBehavior == BatteryThresholdBehavior.LAND_IMMEDIATELY
}

class DjiSdkBatteryStateSource(
    private val state: BatteryState,
) : DjiBatteryStateSource {
    override val chargeRemainingInPercent: Int
        get() = state.chargeRemainingInPercent
    override val voltage: Int
        get() = state.voltage
}
