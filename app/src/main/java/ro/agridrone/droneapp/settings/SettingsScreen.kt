package ro.agridrone.droneapp.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import ro.agridrone.drone.dji.DjiPhotoFormat
import ro.agridrone.droneapp.BuildConfig
import ro.agridrone.droneapp.CrashLogger

@Suppress("LongMethod")
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenDiagnostics: (() -> Unit)? = null,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    val hasCrashReport = CrashLogger.lastCrash(androidx.compose.ui.platform.LocalContext.current) != null

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "Setări server",
            style = MaterialTheme.typography.headlineMedium,
        )
        ServerSettingsFields(
            baseUrl = state.baseUrl,
            devToken = state.devToken,
            onBaseUrlChange = viewModel::onBaseUrlChange,
            onDevTokenChange = viewModel::onDevTokenChange,
        )
        state.error?.let { error ->
            Text(
                text = error,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        PhotoFormatToggle(
            jpegAndDng = state.photoFormat == DjiPhotoFormat.JPEG_DNG,
            onJpegAndDngChange = { enabled ->
                viewModel.onPhotoFormatChange(
                    if (enabled) DjiPhotoFormat.JPEG_DNG else DjiPhotoFormat.JPEG,
                )
            },
        )
        if (BuildConfig.DEBUG) {
            DebugSimulatorToggle(
                enabled = state.simulatedDroneEnabled,
                onEnabledChange = viewModel::onSimulatedDroneChange,
            )
            onOpenDiagnostics?.let { openDiagnostics ->
                TextButton(onClick = openDiagnostics) {
                    Text(
                        if (hasCrashReport) {
                            "Diagnostic DJI (debug) — există un crash înregistrat"
                        } else {
                            "Diagnostic DJI (debug)"
                        },
                    )
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = {
                    if (viewModel.save()) {
                        onBack()
                    }
                },
            ) {
                Text("Salvează")
            }
            TextButton(onClick = onBack) {
                Text("Renunță")
            }
        }
    }
}

@Composable
private fun ServerSettingsFields(
    baseUrl: String,
    devToken: String,
    onBaseUrlChange: (String) -> Unit,
    onDevTokenChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = baseUrl,
        onValueChange = onBaseUrlChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text("URL API") },
        placeholder = { Text("http://192.168.x.x:7100") },
        singleLine = true,
    )
    OutlinedTextField(
        value = devToken,
        onValueChange = onDevTokenChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text("Token dezvoltator") },
        placeholder = { Text("dev-token") },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
    )
    Text(
        text =
            "HTTP fără TLS este permis doar în build-ul debug. " +
                "Tokenul este păstrat în EncryptedSharedPreferences.",
        style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
private fun PhotoFormatToggle(
    jpegAndDng: Boolean,
    onJpegAndDngChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = "Format foto JPEG + DNG",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = "Salvează pe card atât JPEG, cât și DNG (RAW). Implicit: doar JPEG.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Switch(
            checked = jpegAndDng,
            onCheckedChange = onJpegAndDngChange,
        )
    }
}

@Composable
private fun DebugSimulatorToggle(
    enabled: Boolean,
    onEnabledChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = "Dronă simulată",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = "Mod debug: zbor fără dronă reală",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Switch(
            checked = enabled,
            onCheckedChange = onEnabledChange,
        )
    }
}
