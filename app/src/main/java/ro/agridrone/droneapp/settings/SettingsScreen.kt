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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()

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
        OutlinedTextField(
            value = state.baseUrl,
            onValueChange = viewModel::onBaseUrlChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("URL API") },
            placeholder = { Text("http://192.168.x.x:7100") },
            singleLine = true,
        )
        OutlinedTextField(
            value = state.devToken,
            onValueChange = viewModel::onDevTokenChange,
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
        state.error?.let { error ->
            Text(
                text = error,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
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
