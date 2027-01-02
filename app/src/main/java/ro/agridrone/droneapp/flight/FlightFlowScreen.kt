@file:Suppress("LongMethod", "MagicNumber")

package ro.agridrone.droneapp.flight

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel

@Composable
fun FlightFlowScreen(
    onExit: () -> Unit,
    viewModel: FlightViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current
    val stage = state.stage
    DisposableEffect(stage) {
        val activity = context.findActivity()
        val window = activity?.window
        if (stage == FlightStage.FLIGHT) {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            if (stage == FlightStage.FLIGHT) {
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }
    BackHandler(enabled = state.stage == FlightStage.FLIGHT) {
        viewModel.onBackBlocked()
    }
    FlightAlertFeedback(alert = state.alerts.lastOrNull())
    when {
        state.loading -> LoadingScreen(onExit = onExit)
        state.mission == null && state.error != null -> ErrorScreen(message = state.error.orEmpty(), onExit = onExit)
        state.mission != null -> {
            when (state.stage) {
                FlightStage.PREFLIGHT ->
                    PreflightScreenContent(
                        state = state,
                        onAreaClearChange = viewModel::onAreaClearChange,
                        onVlosChange = viewModel::onVlosChange,
                        onWindChange = viewModel::onWindChange,
                        onRetryConnect = viewModel::retryConnect,
                        onStartMission = viewModel::startMission,
                        onBack = onExit,
                    )
                FlightStage.FLIGHT ->
                    FlightScreenContent(
                        state = state,
                        onPauseToggle = viewModel::togglePause,
                        onRth = viewModel::requestRth,
                        onAbort = viewModel::requestAbort,
                        onConfirmBatterySwap = viewModel::confirmBatterySwap,
                        onConfirmTakeoff = viewModel::confirmTakeoff,
                    )
                FlightStage.SUMMARY ->
                    FlightSummaryScreenContent(
                        state = state,
                        onSyncNow = viewModel::syncNow,
                        onResumeMission = viewModel::resumeMission,
                        onExit = onExit,
                    )
            }
        }
        else -> LoadingScreen(onExit = onExit)
    }
}

@Composable
private fun LoadingScreen(onExit: () -> Unit) {
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .background(Color(0xFFF5F7F4))
                .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TextButton(onClick = onExit) { Text("Înapoi") }
        Text(
            text = "Se pregătește misiunea...",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )
        Text("Se încarcă datele misiunii și conexiunea cu drona.")
    }
}

@Composable
private fun ErrorScreen(
    message: String,
    onExit: () -> Unit,
) {
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .background(Color(0xFFF5F7F4))
                .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.Start,
    ) {
        TextButton(onClick = onExit) { Text("Înapoi") }
        Text(
            text = "Nu pot pregăti misiunea",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = message,
            color = Color(0xFFB71C1C),
            style = MaterialTheme.typography.bodyLarge,
        )
        Button(onClick = onExit) { Text("Înapoi la misiuni") }
    }
}

private tailrec fun Context.findActivity(): Activity? =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
