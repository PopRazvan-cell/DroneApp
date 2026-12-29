package ro.agridrone.core.data.repository

import ro.agridrone.core.data.util.UuidV7
import ro.agridrone.core.model.RunEventType

data class NewRunEvent(
    val type: RunEventType,
    val timestamp: Long = System.currentTimeMillis(),
    val pointIndex: Int? = null,
    val filename: String? = null,
    val detailsJson: String? = null,
    val eventId: String = UuidV7.next(timestamp),
)
