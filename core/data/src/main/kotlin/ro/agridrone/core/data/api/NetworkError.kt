package ro.agridrone.core.data.api

class NetworkError(cause: Throwable) :
    Exception("Eroare de rețea: ${cause.message ?: cause.javaClass.simpleName}", cause)
