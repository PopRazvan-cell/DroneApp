@file:Suppress("LongMethod", "MagicNumber", "TooManyFunctions")

package ro.agridrone.droneapp.diag

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import kotlinx.coroutines.delay
import ro.agridrone.drone.api.Telemetry
import ro.agridrone.drone.dji.DjiProductStatus
import ro.agridrone.drone.dji.DjiRawDiagnostics
import ro.agridrone.drone.dji.DjiSdkRegistrationState
import ro.agridrone.drone.dji.DjiSdkStatus
import ro.agridrone.drone.dji.DjiUsbLink
import ro.agridrone.drone.dji.DjiUsbStatus
import ro.agridrone.drone.dji.video.DjiVideoStatus
import ro.agridrone.drone.dji.video.FpvView
import ro.agridrone.drone.dji.video.H264Decoders
import ro.agridrone.droneapp.CrashLogger

@Composable
fun DjiDiagnosticScreen(
    onBack: () -> Unit,
    viewModel: DjiDiagnosticViewModel = hiltViewModel(),
) {
    val sdkStatus by viewModel.sdkStatus.collectAsState()
    val productStatus by viewModel.productStatus.collectAsState()
    val diagnostics by viewModel.diagnostics.collectAsState()
    val telemetry by viewModel.telemetry.collectAsState()
    val connectionMessage by viewModel.connectionMessage.collectAsState()
    val actionMessage by viewModel.actionMessage.collectAsState()
    val lastCrash by viewModel.lastCrash.collectAsState()
    val videoStatus by viewModel.videoStatus.collectAsState()
    val context = LocalContext.current
    val hasLocationPermission =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
    val locationPermissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}
    val usbStatus by produceState(DjiUsbStatus()) {
        while (true) {
            value = DjiUsbLink.status(context)
            delay(USB_STATUS_INTERVAL_MS)
        }
    }
    var showVideo by remember { mutableStateOf(false) }
    var decoderName by remember { mutableStateOf(H264Decoders.recommended) }

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onBack) {
                Text("Înapoi")
            }
            Text(
                text = "Diagnostic DJI (debug)",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = viewModel::startSdk) {
                Text(
                    if (sdkStatus.registrationState == DjiSdkRegistrationState.IDLE ||
                        sdkStatus.registrationState == DjiSdkRegistrationState.ERROR
                    ) {
                        "Pornește / reia SDK DJI"
                    } else {
                        "SDK DJI pornit"
                    },
                )
            }
            Button(onClick = viewModel::connect) {
                Text("Conectează / verifică produsul")
            }
        }
        if (!hasLocationPermission) {
            Button(
                onClick = {
                    locationPermissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION,
                        ),
                    )
                },
            ) {
                Text("Permite locația (GPS)")
            }
        }
        connectionMessage?.let { message ->
            Text(message, style = MaterialTheme.typography.bodyMedium)
        }
        Button(onClick = { showVideo = !showVideo }) {
            Text(if (showVideo) "Oprește video FPV" else "Pornește video FPV")
        }
        if (showVideo) {
            LaunchedEffect(Unit) {
                CrashLogger.beginOperation(context, "pornire FPV")
                delay(FPV_STARTUP_WINDOW_MS)
                CrashLogger.endOperation(context)
            }
            FpvView(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(220.dp),
                decoderName = decoderName,
            )
            TextButton(onClick = { decoderName = H264Decoders.next(decoderName) }) {
                Text("Schimbă decodorul (acum: ${decoderName ?: "implicit"})")
            }
        }
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            lastCrash?.let { crash ->
                Text(
                    text = "Ultimul crash înregistrat:\n$crash",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
                TextButton(onClick = viewModel::clearCrash) {
                    Text("Șterge raportul de crash")
                }
            }
            D10ControlsSection(
                diagnostics = diagnostics,
                actionMessage = actionMessage,
                onStartSimulator = viewModel::startSimulator,
                onStopSimulator = viewModel::stopSimulator,
                onTakeOff = viewModel::takeOff,
                onLand = viewModel::land,
                onReturnToHome = viewModel::returnToHome,
                onEnableVirtualStick = viewModel::enableVirtualStick,
                onDisableVirtualStick = viewModel::disableVirtualStick,
                onSetGimbalDown = viewModel::setGimbalDown,
                onShootPhoto = viewModel::shootPhoto,
                onSetHome = viewModel::setHomeToCurrentLocation,
                onPulseVelocity = viewModel::pulseVelocity,
            )
            VideoStatusSection(videoStatus)
            UsbSection(usbStatus)
            PermissionSection(hasLocationPermission)
            SdkSection(sdkStatus)
            ProductSection(productStatus)
            TelemetrySection(telemetry)
            RawDiagnosticsSection(diagnostics)
        }
    }
}

@Suppress("LongMethod", "LongParameterList")
@Composable
private fun D10ControlsSection(
    diagnostics: DjiRawDiagnostics,
    actionMessage: String?,
    onStartSimulator: () -> Unit,
    onStopSimulator: () -> Unit,
    onTakeOff: () -> Unit,
    onLand: () -> Unit,
    onReturnToHome: () -> Unit,
    onEnableVirtualStick: () -> Unit,
    onDisableVirtualStick: () -> Unit,
    onSetGimbalDown: () -> Unit,
    onShootPhoto: () -> Unit,
    onSetHome: () -> Unit,
    onPulseVelocity: (Double, Double, Double, Double, String) -> Unit,
) {
    SectionHeader("Comenzi D10 — numai simulator DJI, fără elice")
    Text(
        text =
            "Nu monta elicele în timpul acestor teste. Activează simulatorul, apoi decolează " +
                "și testează fiecare axă separat înainte de o misiune.",
        style = MaterialTheme.typography.bodySmall,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (diagnostics.simulatorActive == true) {
            Button(onClick = onStopSimulator) { Text("Oprește simulator DJI") }
        } else {
            Button(onClick = onStartSimulator) { Text("Pornește simulator DJI") }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = onTakeOff) { Text("Decolează") }
        Button(onClick = onLand) { Text("Aterizează") }
        Button(onClick = onReturnToHome) { Text("RTH") }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = onEnableVirtualStick) { Text("Activează VS") }
        Button(onClick = onDisableVirtualStick) { Text("Oprește VS") }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { onPulseVelocity(2.0, 0.0, 0.0, 0.0, "Nord") }) { Text("Nord 1,5 s") }
        Button(onClick = { onPulseVelocity(-2.0, 0.0, 0.0, 0.0, "Sud") }) { Text("Sud 1,5 s") }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { onPulseVelocity(0.0, 2.0, 0.0, 0.0, "Est") }) { Text("Est 1,5 s") }
        Button(onClick = { onPulseVelocity(0.0, -2.0, 0.0, 0.0, "Vest") }) { Text("Vest 1,5 s") }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { onPulseVelocity(0.0, 0.0, -1.0, 0.0, "Sus") }) { Text("Sus 1,5 s") }
        Button(onClick = { onPulseVelocity(0.0, 0.0, 1.0, 0.0, "Jos") }) { Text("Jos 1,5 s") }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { onPulseVelocity(0.0, 0.0, 0.0, 45.0, "Yaw +") }) { Text("Yaw +") }
        Button(onClick = { onPulseVelocity(0.0, 0.0, 0.0, -45.0, "Yaw -") }) { Text("Yaw -") }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = onSetGimbalDown) { Text("Gimbal -90°") }
        Button(onClick = onShootPhoto) { Text("Foto") }
        Button(onClick = onSetHome) { Text("Setează Home") }
    }
    actionMessage?.let { message ->
        Text(message, style = MaterialTheme.typography.bodyMedium)
    }
    DiagnosticRow(
        "Simulator DJI activ",
        (diagnostics.simulatorActive ?: false).toString(),
    )
    DiagnosticRow(
        "Virtual Stick trimiteri / interval / jitter max / erori",
        "${diagnostics.virtualStickSendCount} / ${diagnostics.virtualStickLastIntervalMs} ms / " +
            "${diagnostics.virtualStickMaxJitterMs} ms / ${diagnostics.virtualStickSendErrors}",
    )
    diagnostics.virtualStickLastError?.let { error ->
        DiagnosticRow("Ultima eroare Virtual Stick", error)
    }
    diagnostics.rcInput?.let { input ->
        DiagnosticRow("Intrare RC", input)
    }
}

@Composable
private fun VideoStatusSection(status: DjiVideoStatus) {
    SectionHeader("Video FPV")
    DiagnosticRow(
        "Suprafață / listener / codec",
        "${status.surfaceReady} / ${status.listenerRegistered} / ${status.codecCreated}",
    )
    DiagnosticRow(
        "Dimensiune suprafață",
        "${status.surfaceWidth} x ${status.surfaceHeight}",
    )
    DiagnosticRow(
        "Cadre primite / ultimul cadru",
        "${status.framesReceived} / ${status.lastFrameSize} bytes la ${status.lastFrameAtMs}",
    )
    DiagnosticRow(
        "Decoder / rezoluție video",
        "ok=${status.decoderOk} / ${status.decoderWidth} x ${status.decoderHeight}",
    )
    DiagnosticRow(
        "Decodor folosit / implicit pe telefon",
        "${status.decoderName ?: "implicit"} / ${H264Decoders.systemDefault ?: "-"}",
    )
}

@Composable
private fun UsbSection(status: DjiUsbStatus) {
    SectionHeader("Telecomandă USB")
    DiagnosticRow("Accesoriu / permisiune", "${status.accessory ?: "nedetectat"} / ${status.permissionGranted}")
}

@Composable
private fun PermissionSection(hasLocationPermission: Boolean) {
    SectionHeader("Permisiuni")
    DiagnosticRow("Locație precisă (GPS)", hasLocationPermission.toString())
}

@Composable
private fun SdkSection(status: DjiSdkStatus) {
    SectionHeader("SDK DJI")
    DiagnosticRow("Stare înregistrare", status.registrationState.name)
    DiagnosticRow("Mesaj", status.message)
    DiagnosticRow("Init", "${status.initState ?: "-"} / ${status.initProgress ?: "-"}")
    DiagnosticRow("Descărcare bază de date", "${status.databaseProgressPercent ?: "-"}%")
}

@Composable
private fun ProductSection(status: DjiProductStatus) {
    SectionHeader("Produs")
    DiagnosticRow("Conectat", status.connected.toString())
    DiagnosticRow("Acceptat (Mini 2)", status.accepted.toString())
    DiagnosticRow("Model", status.modelName ?: "-")
    DiagnosticRow("Firmware", status.firmwareVersion ?: "-")
    DiagnosticRow("Mesaj refuz", status.rejectionMessage ?: "-")
}

@Composable
private fun TelemetrySection(telemetry: Telemetry) {
    SectionHeader("Telemetrie mapată")
    DiagnosticRow("Conectat / semnal pierdut", "${telemetry.isConnected} / ${telemetry.isSignalLost}")
    DiagnosticRow("Lat, Lon", "${telemetry.latitude}, ${telemetry.longitude}")
    DiagnosticRow("Altitudine relativă", "${telemetry.altitudeRelativeM} m")
    DiagnosticRow(
        "Viteză N/E/D",
        "${telemetry.velocityNorthMs} / ${telemetry.velocityEastMs} / ${telemetry.velocityDownMs} m/s",
    )
    DiagnosticRow("Heading", "${telemetry.headingDeg}°")
    DiagnosticRow("Baterie", "${telemetry.batteryPct}% · ${telemetry.batteryVoltageMv} mV")
    DiagnosticRow("Timp rămas", "${telemetry.estimatedRemainingFlightTimeS} s")
    DiagnosticRow("Sateliți", telemetry.gpsSatellites.toString())
    DiagnosticRow("Home", "${telemetry.homeLatitude}, ${telemetry.homeLongitude} (${telemetry.homeRecorded})")
    DiagnosticRow("Semnal RC", "${telemetry.rcSignalPct}%")
    DiagnosticRow(
        "Stare zbor",
        "flying=${telemetry.isFlying} home=${telemetry.isReturningHome} landing=${telemetry.isLanding} " +
            "vs=${telemetry.isVirtualStickEnabled}",
    )
    DiagnosticRow("Gimbal pitch", "${telemetry.gimbalPitchDeg}°")
}

@Composable
private fun RawDiagnosticsSection(diagnostics: DjiRawDiagnostics) {
    SectionHeader("Valori brute DJI")
    DiagnosticRow("Timestamp", diagnostics.timestampMs.toString())
    DiagnosticRow(
        "Conectat / model / firmware",
        "${diagnostics.connected} / ${diagnostics.modelName} / ${diagnostics.firmwareVersion}",
    )
    DiagnosticRow("Flight mode", "${diagnostics.flightMode} / ${diagnostics.flightModeString}")
    DiagnosticRow(
        "Flying / going home / go home state",
        "${diagnostics.isFlying} / ${diagnostics.isGoingHome} / ${diagnostics.goHomeExecutionState}",
    )
    DiagnosticRow("Aircraft location", "${diagnostics.latitude}, ${diagnostics.longitude}, ${diagnostics.altitudeM} m")
    DiagnosticRow(
        "Locație keyed (fallback)",
        "${diagnostics.keyedLatitude}, ${diagnostics.keyedLongitude}",
    )
    DiagnosticRow("Velocity X/Y/Z", "${diagnostics.velocityX} / ${diagnostics.velocityY} / ${diagnostics.velocityZ}")
    DiagnosticRow(
        "Head direction / sateliți / GPS",
        "${diagnostics.aircraftHeadDirection} / ${diagnostics.satelliteCount} / ${diagnostics.gpsSignalLevel}",
    )
    DiagnosticRow(
        "Home set / lat / lon",
        "${diagnostics.homeLocationSet} / ${diagnostics.homeLatitude} / ${diagnostics.homeLongitude}",
    )
    DiagnosticRow(
        "Home keyed (fallback)",
        "${diagnostics.keyedHomeLatitude} / ${diagnostics.keyedHomeLongitude}",
    )
    DiagnosticRow(
        "Baterie % / mV / mA / mAh / full / temp",
        "${diagnostics.batteryPercent} / ${diagnostics.batteryVoltageMv} / ${diagnostics.batteryCurrentMa} / " +
            "${diagnostics.batteryRemainingMah} / ${diagnostics.batteryFullCapacityMah} / " +
            "${diagnostics.batteryTemperatureC}",
    )
    DiagnosticRow(
        "Avertizări baterie / wind / max",
        "${diagnostics.lowBatteryWarning} / ${diagnostics.seriousLowBatteryWarning} / " +
            "${diagnostics.batteryThresholdBehavior} / ${diagnostics.windWarning} / " +
            "${diagnostics.maxHeightReached} / ${diagnostics.maxRadiusReached}",
    )
    DiagnosticRow(
        "IMU preheat / landing confirmare",
        "${diagnostics.imuPreheating} / ${diagnostics.landingConfirmationNeeded}",
    )
    DiagnosticRow("Semnal uplink / downlink", "${diagnostics.uplinkSignalLevel} / ${diagnostics.downlinkSignalLevel}")
    diagnostics.diagnostics.forEach { item ->
        DiagnosticRow(
            "Diagnostic ${item.type}#${item.code}",
            "${item.reason} | ${item.solution.orEmpty()}",
        )
    }
    diagnostics.recentEvents.forEach { event ->
        Text(event, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
private fun DiagnosticRow(
    label: String,
    value: String,
) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium)
        Text(value, style = MaterialTheme.typography.bodySmall)
    }
}

private const val FPV_STARTUP_WINDOW_MS = 1_500L
private const val USB_STATUS_INTERVAL_MS = 1_000L
