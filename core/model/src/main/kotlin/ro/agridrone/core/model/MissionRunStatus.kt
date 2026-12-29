package ro.agridrone.core.model

enum class MissionRunStatus(val wire: String) {
    IN_PROGRESS("in_progress"),
    COMPLETED("completed"),
    ABORTED("aborted"),
    PARTIAL("partial"),
    ;

    val isFinal: Boolean
        get() = this != IN_PROGRESS

    companion object {
        fun fromWire(value: String): MissionRunStatus? = entries.firstOrNull { it.wire == value }
    }
}
