package ro.agridrone.drone.api

open class DroneException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

class NotConnectedException : DroneException("Drona nu este conectată.")

class PhotoRefusedException(
    message: String,
) : DroneException(message)
