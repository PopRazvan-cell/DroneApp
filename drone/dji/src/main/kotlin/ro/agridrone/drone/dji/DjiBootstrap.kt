package ro.agridrone.drone.dji

import android.app.Application
import com.cySdkyc.clx.Helper

/**
 * Punctul de intrare pentru instalarea pachetului de protecție/deșifrare DJI.
 * Trebuie apelat în Application.attachBaseContext, înainte de orice clasă DJI.
 */
object DjiBootstrap {
    fun install(application: Application) {
        Helper.install(application)
    }
}
