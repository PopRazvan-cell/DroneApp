@file:Suppress("MagicNumber", "DEPRECATION")

package ro.agridrone.droneapp.flight

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay

@Composable
fun FlightAlertFeedback(alert: FlightAlert?) {
    val context = LocalContext.current
    LaunchedEffect(alert?.id) {
        val current = alert ?: return@LaunchedEffect
        if (current.level == FlightAlertLevel.INFO) {
            return@LaunchedEffect
        }
        val critical = current.level == FlightAlertLevel.CRITICAL
        runCatching { vibrate(context, critical) }
        val tone = runCatching { ToneGenerator(AudioManager.STREAM_ALARM, 95) }.getOrNull()
        if (tone != null) {
            try {
                tone.startTone(
                    if (critical) ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD else ToneGenerator.TONE_PROP_BEEP2,
                    500,
                )
                delay(650)
            } finally {
                runCatching { tone.release() }
            }
        }
    }
}

private fun vibrate(
    context: Context,
    critical: Boolean,
) {
    val duration = if (critical) 500L else 250L
    val vibrator =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    if (vibrator == null || !vibrator.hasVibrator()) {
        return
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        vibrator.vibrate(VibrationEffect.createOneShot(duration, VibrationEffect.DEFAULT_AMPLITUDE))
    } else {
        vibrator.vibrate(duration)
    }
}
