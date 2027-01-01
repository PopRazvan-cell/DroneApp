@file:Suppress("MagicNumber", "TooGenericExceptionCaught", "TooManyFunctions")

package ro.agridrone.drone.dji

import android.content.Context
import dji.common.error.DJIError
import dji.common.error.DJISDKError
import dji.common.product.Model
import dji.sdk.base.BaseComponent
import dji.sdk.base.BaseProduct
import dji.sdk.sdkmanager.DJISDKInitEvent
import dji.sdk.sdkmanager.DJISDKManager
import kotlinx.coroutines.flow.update
import java.util.concurrent.CopyOnWriteArrayList

enum class DjiSdkRegistrationState {
    IDLE,
    REGISTERING,
    REGISTERED,
    ERROR,
}

data class DjiSdkStatus(
    val registrationState: DjiSdkRegistrationState = DjiSdkRegistrationState.IDLE,
    val message: String = "SDK DJI neînregistrat încă.",
    val initState: String? = null,
    val initProgress: Int? = null,
    val databaseProgressPercent: Int? = null,
)

data class DjiProductStatus(
    val connected: Boolean = false,
    val accepted: Boolean = false,
    val modelName: String? = null,
    val firmwareVersion: String? = null,
    val rejectionMessage: String? = null,
)

object DjiSdkManager {
    private val _sdkStatus = DjiSdkState.mutableSdkStatus
    private val _productStatus = DjiSdkState.mutableProductStatus

    private val listeners = CopyOnWriteArrayList<(BaseProduct?) -> Unit>()

    @Volatile
    private var currentProduct: BaseProduct? = null

    @Volatile
    private var initializationStarted = false

    fun initialize(context: Context) {
        if (initializationStarted) {
            return
        }
        synchronized(this) {
            if (initializationStarted) {
                return
            }
            initializationStarted = true
        }
        val appContext = context.applicationContext
        _sdkStatus.update {
            it.copy(
                registrationState = DjiSdkRegistrationState.REGISTERING,
                message = "Se înregistrează SDK DJI...",
            )
        }
        try {
            registerWithDji(appContext)
        } catch (error: Throwable) {
            _sdkStatus.update {
                it.copy(
                    registrationState = DjiSdkRegistrationState.ERROR,
                    message = "Nu am putut porni înregistrarea SDK DJI: ${error.message ?: error.javaClass.simpleName}",
                )
            }
            initializationStarted = false
        }
    }

    private fun registerWithDji(appContext: Context) {
        DJISDKManager.getInstance().registerApp(appContext, callback)
    }

    internal fun addProductListener(listener: (BaseProduct?) -> Unit): AutoCloseable {
        listeners += listener
        listener(currentProduct?.takeIf { _productStatus.value.accepted })
        return AutoCloseable { listeners -= listener }
    }

    fun retryRegistration(context: Context) {
        val state = _sdkStatus.value.registrationState
        if (state == DjiSdkRegistrationState.REGISTERED || state == DjiSdkRegistrationState.REGISTERING) {
            return
        }
        synchronized(this) {
            initializationStarted = false
        }
        initialize(context)
    }

    internal fun requestProductReconnect() {
        runCatching { DJISDKManager.getInstance().startConnectionToProduct() }
    }

    /** Recitește produsul din SDK: drona sau modelul pot apărea după `onProductConnect`, fără alt callback. */
    internal fun refreshProduct() {
        if (currentProduct != null) {
            return
        }
        val product = runCatching { DJISDKManager.getInstance().product }.getOrNull()
        if (product?.isConnected == true) {
            handleProduct(product)
        }
    }

    private val callback =
        object : DJISDKManager.SDKManagerCallback {
            override fun onRegister(error: DJIError?) {
                if (isRegistrationSuccess(error)) {
                    _sdkStatus.update {
                        it.copy(
                            registrationState = DjiSdkRegistrationState.REGISTERED,
                            message = "SDK DJI înregistrat cu succes.",
                        )
                    }
                    requestProductReconnect()
                } else {
                    _sdkStatus.update {
                        it.copy(
                            registrationState = DjiSdkRegistrationState.ERROR,
                            message = registrationErrorMessage(error),
                        )
                    }
                }
            }

            override fun onProductDisconnect() {
                currentProduct = null
                _productStatus.value =
                    DjiProductStatus(
                        connected = false,
                        accepted = false,
                        rejectionMessage = null,
                    )
                notifyProductListeners(null)
            }

            override fun onProductConnect(baseProduct: BaseProduct?) {
                handleProduct(baseProduct)
            }

            override fun onProductChanged(baseProduct: BaseProduct?) {
                handleProduct(baseProduct)
            }

            override fun onComponentChange(
                key: BaseProduct.ComponentKey?,
                oldComponent: BaseComponent?,
                newComponent: BaseComponent?,
            ) {
                newComponent?.setComponentListener { refreshProduct() }
                val product = currentProduct
                if (product == null) {
                    refreshProduct()
                    return
                }
                if (key == BaseProduct.ComponentKey.FLIGHT_CONTROLLER ||
                    key == BaseProduct.ComponentKey.BATTERY ||
                    key == BaseProduct.ComponentKey.AIR_LINK
                ) {
                    notifyProductListeners(product)
                }
            }

            override fun onInitProcess(
                event: DJISDKInitEvent?,
                totalProcess: Int,
            ) {
                _sdkStatus.update {
                    it.copy(
                        initState = event?.initializationState?.name,
                        initProgress = totalProcess,
                    )
                }
            }

            override fun onDatabaseDownloadProgress(
                current: Long,
                total: Long,
            ) {
                val percent =
                    if (total > 0L) {
                        ((current * 100L) / total).toInt().coerceIn(0, 100)
                    } else {
                        0
                    }
                _sdkStatus.update { it.copy(databaseProgressPercent = percent) }
            }
        }

    private fun handleProduct(baseProduct: BaseProduct?) {
        if (baseProduct == null || !baseProduct.isConnected) {
            currentProduct = null
            _productStatus.value = DjiProductStatus()
            notifyProductListeners(null)
            return
        }
        val model = baseProduct.model
        val status =
            DjiProductEvaluator.evaluate(
                modelName = model?.displayName ?: model?.name,
                modelKnown = model != null && model !in UNKNOWN_MODELS,
                isMini2 = model == Model.DJI_MINI_2,
                firmwareVersion = baseProduct.firmwarePackageVersion,
            )
        _productStatus.value = status
        currentProduct = if (status.accepted) baseProduct else null
        notifyProductListeners(currentProduct)
    }

    private val UNKNOWN_MODELS by lazy { setOf(Model.UNKNOWN_AIRCRAFT, Model.UNKNOWN_HANDHELD, Model.DISCONNECT) }

    private fun notifyProductListeners(product: BaseProduct?) {
        listeners.forEach { listener ->
            runCatching { listener(product) }
        }
    }

    private fun isRegistrationSuccess(error: DJIError?): Boolean =
        error == null ||
            error.errorCode == 0 ||
            error == DJISDKError.REGISTRATION_SUCCESS

    private fun registrationErrorMessage(error: DJIError?): String =
        when (error) {
            null, DJISDKError.REGISTRATION_SUCCESS -> "SDK DJI înregistrat cu succes."
            DJISDKError.COULD_NOT_CONNECT_TO_INTERNET, DJISDKError.HTTP_TIMEOUT ->
                "Fără internet la prima înregistrare DJI. Conectează telefonul la internet și repornește aplicația."
            DJISDKError.INVALID_APP_KEY,
            DJISDKError.APP_KEY_NOT_EXIST,
            DJISDKError.EMPTY_APP_KEY,
            DJISDKError.APP_KEY_NOT_ENROLLED_BY_BETA_SDK,
            DJISDKError.INVALID_APP_KEY_FOR_BETA_VERSION,
            DJISDKError.BUNDLE_NOT_MATCH,
            DJISDKError.DEVICE_NOT_MATCH,
            DJISDKError.APP_KEY_INVALID_PLATFORM,
            DJISDKError.APP_KEY_PROHIBITED,
            DJISDKError.APP_KEY_BLOCKED,
            DJISDKError.INVALID_METADATA,
            -> "Cheia DJI din local.properties nu este validă pentru această aplicație (verifică package-ul și cheia)."
            else ->
                "Înregistrarea SDK DJI a eșuat: ${error.description ?: error.toString()}"
        }
}
