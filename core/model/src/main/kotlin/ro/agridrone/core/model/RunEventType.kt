package ro.agridrone.core.model

enum class RunEventType(val wire: String) {
    RUN_STARTED("run_started"),
    PREFLIGHT_PASSED("preflight_passed"),
    TAKEOFF("takeoff"),
    LEG_STARTED("leg_started"),
    PHOTO_TAKEN("photo_taken"),
    PAUSED("paused"),
    RESUMED("resumed"),
    BATTERY_SWAP_REQUIRED("battery_swap_required"),
    RTH_STARTED("rth_started"),
    LANDED("landed"),
    PILOT_OVERRIDE("pilot_override"),
    GEOFENCE_BREACH("geofence_breach"),
    SIGNAL_LOST("signal_lost"),
    ERROR("error"),
    RUN_FINISHED("run_finished"),
    ;

    companion object {
        fun fromWire(value: String): RunEventType? = entries.firstOrNull { it.wire == value }
    }
}
