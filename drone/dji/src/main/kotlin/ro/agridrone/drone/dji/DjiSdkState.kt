package ro.agridrone.drone.dji

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Stare pură Kotlin, fără referințe către clasele DJI. Ecranul de diagnostic
 * o poate citi fără să declanșeze încărcarea SDK-ului DJI.
 */
object DjiSdkState {
    internal val mutableSdkStatus = MutableStateFlow(DjiSdkStatus())
    val sdkStatus: StateFlow<DjiSdkStatus> = mutableSdkStatus.asStateFlow()

    internal val mutableProductStatus = MutableStateFlow(DjiProductStatus())
    val productStatus: StateFlow<DjiProductStatus> = mutableProductStatus.asStateFlow()
}
