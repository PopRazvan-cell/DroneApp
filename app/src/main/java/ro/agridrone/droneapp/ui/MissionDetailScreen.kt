package ro.agridrone.droneapp.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import ro.agridrone.core.mission.MissionPlan
import ro.agridrone.droneapp.map.MissionMapView
import ro.agridrone.droneapp.missions.MissionDetailUiState
import ro.agridrone.droneapp.missions.MissionDetailViewModel
import java.util.Locale

@Composable
fun MissionDetailScreen(
    onBack: () -> Unit,
    onStartFlight: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MissionDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()

    Column(
        modifier =
            modifier
                .fillMaxSize(),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onBack) {
                Text("Înapoi")
            }
            Text(
                text = "Detaliu misiune",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        MissionDetailBody(state = state, onStartFlight = onStartFlight)
    }
}

@Composable
private fun MissionDetailBody(
    state: MissionDetailUiState,
    onStartFlight: () -> Unit,
) {
    when {
        state.loading -> Text("Se încarcă misiunea...", modifier = Modifier.padding(16.dp))
        state.error != null ->
            Text(
                text = state.error,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(16.dp),
            )
        state.mission != null -> MissionDetailContent(mission = state.mission, onStartFlight = onStartFlight)
    }
}

@Composable
private fun MissionDetailContent(
    mission: MissionPlan,
    onStartFlight: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = mission.name,
                style = MaterialTheme.typography.headlineSmall,
            )
            Text("Parcelă: ${mission.parcelId}")
            Text(
                "Durată: ${String.format(Locale.US, "%.1f", mission.estimates.durationMin)} min · " +
                    "Poze: ${mission.estimates.photos} · Baterii: ${mission.estimates.batteries}",
            )
            Text(
                "Altitudine: ${mission.altitudeM} m · Viteză: ${mission.speedMs} m/s · " +
                    "Mod: ${mission.captureMode}",
            )
        }
        Button(
            onClick = onStartFlight,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Text("Pregătește zborul")
        }
        MissionMapView(
            mission = mission,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(top = 12.dp),
        )
        Text(
            text = "Fond hartă: © Esri — Maxar, Earthstar Geographics",
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
    }
}
