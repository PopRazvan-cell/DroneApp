package ro.agridrone.core.data.api

class ApiError(
    val status: Int,
    val title: String,
    val detail: String,
) : Exception("$status $title: $detail")
