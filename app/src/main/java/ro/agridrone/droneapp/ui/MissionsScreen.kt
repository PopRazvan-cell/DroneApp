package ro.agridrone.droneapp.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import ro.agridrone.droneapp.missions.MissionListItem
import ro.agridrone.droneapp.missions.MissionsUiState
import ro.agridrone.droneapp.missions.MissionsViewModel
import java.util.Locale

@Composable
fun MissionsScreen(
    onOpenSettings: () -> Unit,
    onOpenMission: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MissionsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()

    LaunchedEffect(Unit) {
        viewModel.refresh()
    }

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MissionsHeader(onOpenSettings = onOpenSettings)
        MissionsBody(
            state = state,
            actions =
                MissionsActions(
                    onOpenSettings = onOpenSettings,
                    onOpenMission = onOpenMission,
                    onDownload = viewModel::download,
                    onDownloadOfflineMap = viewModel::downloadOfflineMap,
                    onRefresh = viewModel::refresh,
                ),
        )
    }
}

@Composable
private fun MissionsHeader(onOpenSettings: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "Misiuni",
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onOpenSettings) {
            Text("Setări")
        }
    }
}

private data class MissionsActions(
    val onOpenSettings: () -> Unit,
    val onOpenMission: (String) -> Unit,
    val onDownload: (String) -> Unit,
    val onDownloadOfflineMap: (String) -> Unit,
    val onRefresh: () -> Unit,
)

@Composable
private fun ColumnScope.MissionsBody(
    state: MissionsUiState,
    actions: MissionsActions,
) {
    if (!state.configured) {
        Text("Configurează URL-ul API-ului și tokenul de dezvoltare din Setări.")
        Button(onClick = actions.onOpenSettings) {
            Text("Deschide setările")
        }
        return
    }

    if (state.loading) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        Text("Se încarcă misiunile de la server...")
    }

    state.error?.let { error ->
        Text(
            text = error,
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
        )
    }

    state.downloadError?.let { error ->
        Text(
            text = error,
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
        )
    }

    state.serverStatus?.let { status ->
        Text("Server: $status (v${state.serverVersion.orEmpty()})")
    }

    Text("Misiuni gata de zbor: ${state.missions.size}")
    if (state.missions.isEmpty() && !state.loading && state.error == null) {
        Text("Nu există misiuni cu statusul ready.")
    }

    LazyColumn(
        modifier = Modifier.weight(1f),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(state.missions, key = { it.id }) { mission ->
            MissionCard(
                mission = mission,
                downloadingMissionId = state.downloadingMissionId,
                actions = actions,
            )
        }
    }

    Button(onClick = actions.onRefresh) {
        Text("Reîncarcă")
    }
}

@Composable
private fun MissionCard(
    mission: MissionListItem,
    downloadingMissionId: String?,
    actions: MissionsActions,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = mission.name,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                if (mission.downloaded) {
                    Text(
                        text = "Disponibil offline",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            Text("Parcelă: ${mission.parcelId.ifBlank { "-" }}")
            Text(
                "Durată: ${formatDuration(mission.durationMin)} · " +
                    "Poze: ${mission.photos ?: "-"} · Baterii: ${mission.batteries ?: "-"}",
            )
            mission.offlineStatus?.let { status ->
                Text(
                    text = status,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (mission.downloaded) {
                Button(onClick = { actions.onOpenMission(mission.id) }) {
                    Text("Deschide harta")
                }
                if (!mission.offlineMapReady) {
                    TextButton(
                        onClick = { actions.onDownloadOfflineMap(mission.id) },
                        enabled = !mission.offlineMapDownloading,
                    ) {
                        Text(if (mission.offlineMapDownloading) "Se descarcă harta..." else "Descarcă harta offline")
                    }
                }
            } else {
                Button(
                    onClick = { actions.onDownload(mission.id) },
                    enabled = downloadingMissionId == null,
                ) {
                    Text(if (downloadingMissionId == mission.id) "Se descarcă..." else "Descarcă")
                }
            }
        }
    }
}

private fun formatDuration(durationMin: Double?): String {
    return durationMin?.let { String.format(Locale.US, "%.1f min", it) } ?: "-"
}
