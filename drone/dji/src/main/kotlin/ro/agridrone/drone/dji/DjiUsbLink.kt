package ro.agridrone.drone.dji

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbManager
import dji.sdk.sdkmanager.DJISDKManager

data class DjiUsbStatus(
    val accessory: String? = null,
    val permissionGranted: Boolean = false,
)

/** Legătura USB cu RC-N1. SDK-ul DJI află de cablu numai dacă aplicația îi retransmite evenimentul Android. */
object DjiUsbLink {
    /** De apelat din `onNewIntent` al activității care are filtrul USB_ACCESSORY_ATTACHED. */
    fun onNewIntent(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action == UsbManager.ACTION_USB_ACCESSORY_ATTACHED) {
            notifySdk(context)
        }
    }

    fun notifySdk(context: Context) {
        runCatching { context.sendBroadcast(Intent(DJISDKManager.USB_ACCESSORY_ATTACHED)) }
    }

    fun status(context: Context): DjiUsbStatus {
        val manager = usbManager(context)
        val accessory = manager?.accessoryList?.firstOrNull() ?: return DjiUsbStatus()
        return DjiUsbStatus(
            accessory = "${accessory.manufacturer} ${accessory.model}",
            permissionGranted = manager.hasPermission(accessory),
        )
    }

    /** Afișează dialogul Android de permisiune; rezultatul se citește apoi din [status]. */
    fun requestPermission(context: Context) {
        val manager = usbManager(context) ?: return
        val accessory = manager.accessoryList?.firstOrNull() ?: return
        val result =
            PendingIntent.getBroadcast(
                context,
                0,
                Intent(ACTION_PERMISSION_RESULT).setPackage(context.packageName),
                PendingIntent.FLAG_IMMUTABLE,
            )
        manager.requestPermission(accessory, result)
    }

    private fun usbManager(context: Context) = context.getSystemService(Context.USB_SERVICE) as? UsbManager

    private const val ACTION_PERMISSION_RESULT = "ro.agridrone.drone.dji.USB_PERMISSION"
}
