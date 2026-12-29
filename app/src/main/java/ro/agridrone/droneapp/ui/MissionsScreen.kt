package ro.agridrone.droneapp.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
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
import ro.agridrone.droneapp.missions.MissionsUiState
import ro.agridrone.droneapp.missions.MissionsViewModel

@Composable
fun MissionsScreen(
    onOpenSettings: () -> Unit,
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
                .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MissionsHeader(onOpenSettings = onOpenSettings)
        MissionsContent(
            state = state,
            onOpenSettings = onOpenSettings,
            onRefresh = viewModel::refresh,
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

@Composable
private fun MissionsContent(
    state: MissionsUiState,
    onOpenSettings: () -> Unit,
    onRefresh: () -> Unit,
) {
    if (!state.configured) {
        Text("Configurează URL-ul API-ului și tokenul de dezvoltare din Setări.")
        Button(onClick = onOpenSettings) {
            Text("Deschide setările")
        }
        return
    }

    if (state.loading) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        Text("Se încarcă datele de la server...")
    }

    state.error?.let { error ->
        Text(
            text = error,
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
        )
    }

    state.serverStatus?.let { status ->
        Text("Server: $status (v${state.serverVersion.orEmpty()})")
    }

    if (!state.loading && state.error == null) {
        Text("Misiuni gata de zbor: ${state.total}")
        if (state.missions.isEmpty()) {
            Text("Nu există misiuni cu statusul ready.")
        } else {
            state.missions.forEach { mission ->
                Text("• ${mission.name}")
            }
        }
    }

    Button(onClick = onRefresh) {
        Text("Reîncarcă")
    }
}
