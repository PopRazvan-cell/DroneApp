@file:Suppress("LongMethod", "LongParameterList", "MagicNumber", "TooManyFunctions")

package ro.agridrone.droneapp.flight

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ro.agridrone.core.mission.safety.PreflightCheck
import ro.agridrone.core.mission.safety.PreflightCheckId
import java.util.Locale

private val PassedGreen = Color(0xFF1B5E20)
private val PassedGreenBackground = Color(0xFFE8F5E9)
private val FailedRed = Color(0xFFB71C1C)
private val FailedRedBackground = Color(0xFFFFEBEE)

@Composable
fun PreflightScreenContent(
    state: FlightUiState,
    onAreaClearChange: (Boolean) -> Unit,
    onVlosChange: (Boolean) -> Unit,
    onWindChange: (Boolean) -> Unit,
    onRetryConnect: () -> Unit,
    onStartMission: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val mission = state.mission
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .background(Color(0xFFF5F7F4))
                .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onBack) {
                Text("Renunță")
            }
            Text(
                text = "Pre-zbor",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f).padding(start = 8.dp),
            )
            Box(
                modifier =
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (state.simulated) Color(0xFF4A148C) else Color(0xFF0D47A1))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(
                    text = if (state.simulated) "SIMULATOR" else "DJI MINI 2",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                )
            }
        }
        if (mission != null) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = Color.White),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(mission.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(
                        String.format(
                            Locale.US,
                            "Altitudine %.0f m · Viteză %.1f m/s · Poze %d · Baterii %d",
                            mission.altitudeM,
                            mission.speedMs,
                            mission.photoPoints.size,
                            state.totalBatteries,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        "Mod captură: ${mission.captureMode}",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
        ConnectionCard(state = state, onRetryConnect = onRetryConnect)
        state.error?.let { error ->
            Text(
                text = error,
                color = FailedRed,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Checklist pre-zbor",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            if (state.preflightChecks.isEmpty()) {
                Text("Se așteaptă conectarea și telemetria dronei...", style = MaterialTheme.typography.bodyMedium)
            } else {
                state.preflightChecks.forEach { check -> PreflightCheckRow(check) }
            }
            Text(
                text = "Confirmări pilot",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 4.dp),
            )
            ConfirmationRow(
                label = "Zona de zbor este liberă de oameni și obstacole",
                checked = state.pilotConfirmations.areaClear,
                onCheckedChange = onAreaClearChange,
                testTag = "confirm_area_clear",
            )
            ConfirmationRow(
                label = "Am vizibilitate directă (VLOS) asupra dronei",
                checked = state.pilotConfirmations.vlos,
                onCheckedChange = onVlosChange,
                testTag = "confirm_vlos",
            )
            ConfirmationRow(
                label = "Vântul și condițiile sunt acceptabile",
                checked = state.pilotConfirmations.windAcceptable,
                onCheckedChange = onWindChange,
                testTag = "confirm_wind",
            )
        }
        if (!state.canStartMission) {
            val startHint =
                if (!state.controllerConnected) {
                    "Conectează drona pentru a putea porni misiunea."
                } else {
                    "Pornește misiunea doar când toate verificările sunt verzi și confirmările sunt bifate."
                }
            Text(
                text = startHint,
                style = MaterialTheme.typography.bodyMedium,
                color = Color(0xFF7A1F1F),
            )
        }
        Button(
            onClick = onStartMission,
            enabled = state.canStartMission,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .testTag("preflight_start"),
        ) {
            Text(
                text = "Pornește misiunea",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Spacer(Modifier.height(2.dp))
    }
}

@Composable
private fun ConnectionCard(
    state: FlightUiState,
    onRetryConnect: () -> Unit,
) {
    val connected = state.controllerConnected
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors =
            CardDefaults.cardColors(
                containerColor = if (connected) PassedGreenBackground else FailedRedBackground,
            ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = if (connected) "✓" else "✗",
                color = if (connected) PassedGreen else FailedRed,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (connected) "Dronă conectată" else "Dronă neconectată",
                    fontWeight = FontWeight.Bold,
                    color = if (connected) PassedGreen else FailedRed,
                )
                state.controllerMessage?.let { message ->
                    Text(message, style = MaterialTheme.typography.bodySmall)
                }
            }
            TextButton(onClick = onRetryConnect) {
                Text("Reconectează")
            }
        }
    }
}

@Composable
private fun PreflightCheckRow(check: PreflightCheck) {
    val passed = check.passed
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(if (passed) PassedGreenBackground else FailedRedBackground)
                .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = if (passed) "✓" else "✗",
            color = if (passed) PassedGreen else FailedRed,
            fontWeight = FontWeight.Bold,
            fontSize = 22.sp,
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = checkLabel(check.id),
                fontWeight = FontWeight.Bold,
                color = if (passed) PassedGreen else FailedRed,
            )
            Text(
                text = check.message,
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFF263238),
            )
        }
        Text(
            text = if (passed) "OK" else "BLOCAT",
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
            color = if (passed) PassedGreen else FailedRed,
        )
    }
}

@Composable
private fun ConfirmationRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
    }
}

private fun checkLabel(id: PreflightCheckId): String =
    when (id) {
        PreflightCheckId.MISSION_VALID -> "Misiune validă"
        PreflightCheckId.MISSION_ALTITUDE -> "Altitudine misiune"
        PreflightCheckId.GPS_SATELLITES -> "Sateliți GPS"
        PreflightCheckId.HOME_RECORDED -> "Punct Home"
        PreflightCheckId.BATTERY_LEVEL -> "Baterie"
        PreflightCheckId.GEOFENCE_PROXIMITY -> "Poziție față de geofence"
        PreflightCheckId.PILOT_AREA_CLEAR -> "Zonă liberă confirmată"
        PreflightCheckId.PILOT_VLOS -> "Vizibilitate directă (VLOS)"
        PreflightCheckId.PILOT_WIND -> "Vânt acceptabil"
    }
