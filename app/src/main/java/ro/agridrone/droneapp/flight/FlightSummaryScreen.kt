@file:Suppress("LongMethod", "MagicNumber")

package ro.agridrone.droneapp.flight

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import java.util.Locale
import kotlin.math.roundToLong

@Composable
fun FlightSummaryScreenContent(
    state: FlightUiState,
    onSyncNow: () -> Unit,
    onResumeMission: () -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val summary = state.summary
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .background(Color(0xFFF5F7F4))
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Zbor încheiat",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onExit) {
                Text("Înapoi la misiuni")
            }
        }
        state.mission?.let { mission ->
            Text(
                text = mission.name,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
        }
        if (summary == null) {
            Text("Se pregătește rezumatul...")
            return@Column
        }
        val (outcomeLabel, outcomeColor, outcomeBackground) =
            when (summary.outcome) {
                FlightOutcome.COMPLETED ->
                    Triple("MISIUNE COMPLETĂ", Color(0xFF1B5E20), Color(0xFFE8F5E9))
                FlightOutcome.PARTIAL ->
                    Triple("MISIUNE PARȚIALĂ", Color(0xFF8A4B00), Color(0xFFFFF3E0))
                FlightOutcome.ABORTED ->
                    Triple("MISIUNE ABORTATĂ", Color(0xFFB71C1C), Color(0xFFFFEBEE))
            }
        Text(
            text = outcomeLabel,
            color = outcomeColor,
            fontSize = 20.sp,
            fontWeight = FontWeight.Black,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(outcomeBackground)
                    .padding(14.dp)
                    .testTag("summary_outcome"),
        )
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color.White),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SummaryRow("Poze făcute", summary.photosTaken.toString())
                SummaryRow("Poze ratate", summary.missedPoints.toString())
                SummaryRow("Durată", formatSummaryDuration(summary.durationMs))
                SummaryRow(
                    "Baterii folosite",
                    "${summary.batteriesUsed} / ${state.totalBatteries}",
                )
                summary.lastPointIndex?.let { last ->
                    SummaryRow("Ultimul punct confirmat", last.toString())
                }
            }
        }
        if (state.syncRequested) {
            Text(
                "Sincronizarea a fost programată. Jurnalul va fi trimis când telefonul are rețea.",
                color = Color(0xFF1B5E20),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Button(
            onClick = onSyncNow,
            modifier = Modifier.fillMaxWidth().height(56.dp).testTag("summary_sync"),
        ) {
            Text("Sincronizează acum", fontSize = 17.sp, fontWeight = FontWeight.Bold)
        }
        if (summary.outcome != FlightOutcome.COMPLETED) {
            OutlinedButton(
                onClick = onResumeMission,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .testTag("summary_resume"),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF0D47A1)),
            ) {
                Text("Reia misiunea", fontSize = 17.sp, fontWeight = FontWeight.Bold)
            }
        }
        Text(
            text =
                "Rulează din nou checklist-ul pre-zbor și confirmările pilotului înainte de a reporni misiunea.",
            style = MaterialTheme.typography.bodySmall,
            color = Color(0xFF455A64),
        )
    }
}

@Composable
private fun SummaryRow(
    label: String,
    value: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Bold,
        )
    }
}

private fun formatSummaryDuration(ms: Long): String {
    val totalSeconds = (ms / 1000.0).roundToLong().coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%d:%02d", minutes, seconds)
}
