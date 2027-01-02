@file:Suppress(
    "CyclomaticComplexMethod",
    "LongMethod",
    "LongParameterList",
    "MagicNumber",
    "TooManyFunctions",
)

package ro.agridrone.droneapp.flight

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ro.agridrone.core.mission.MissionPlan
import ro.agridrone.core.mission.executor.ExecutorState
import ro.agridrone.drone.dji.video.FpvView
import ro.agridrone.droneapp.map.FlightMapOverlay
import ro.agridrone.droneapp.map.FlightMapView
import java.util.Locale
import kotlin.math.hypot
import kotlin.math.roundToInt

private val FlightBackground = Color(0xFF081016)
private val FlightPanelBackground = Color(0xFF101A22)
private val FlightBarBackground = Color(0xFF0D171F)
private val FlightBorder = Color(0xFF38505F)
private val FlightText = Color(0xFFF5F7F8)
private val FlightMuted = Color(0xFFB8C7D1)
private val StatusGreen = Color(0xFF00C853)
private val StatusAmber = Color(0xFFFFB300)
private val StatusBlue = Color(0xFF40C4FF)
private val StatusRed = Color(0xFFEF5350)
private val StatusCyan = Color(0xFF26C6DA)

private enum class FlightPanel {
    FPV,
    MAP,
}

@Composable
fun FlightScreenContent(
    state: FlightUiState,
    onPauseToggle: () -> Unit,
    onRth: () -> Unit,
    onAbort: () -> Unit,
    onConfirmBatterySwap: () -> Unit,
    onConfirmTakeoff: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var expandedPanel by remember { mutableStateOf<FlightPanel?>(null) }
    val mission = state.mission
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .background(FlightBackground),
    ) {
        FlightTopBar(state = state)
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(4.dp),
        ) {
            if (mission != null) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (expandedPanel == null || expandedPanel == FlightPanel.FPV) {
                        FpvPanel(
                            state = state,
                            mission = mission,
                            expanded = expandedPanel == FlightPanel.FPV,
                            onToggleExpand = {
                                expandedPanel =
                                    if (expandedPanel == FlightPanel.FPV) {
                                        null
                                    } else {
                                        FlightPanel.FPV
                                    }
                            },
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                    if (expandedPanel == null || expandedPanel == FlightPanel.MAP) {
                        MapPanel(
                            state = state,
                            mission = mission,
                            expanded = expandedPanel == FlightPanel.MAP,
                            onToggleExpand = {
                                expandedPanel =
                                    if (expandedPanel == FlightPanel.MAP) {
                                        null
                                    } else {
                                        FlightPanel.MAP
                                    }
                            },
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                }
            }
            when (state.executorState) {
                ExecutorState.BATTERY_SWAP ->
                    OverlayCard(
                        title = "Schimbă bateria ${state.currentBattery} / ${state.totalBatteries}",
                        message = "Aterizează, schimbă bateria, apoi apasă butonul pentru a continua.",
                        buttonLabel = "Am schimbat bateria — continuă",
                        buttonTag = "battery_swap_continue",
                        onClick = onConfirmBatterySwap,
                        modifier = Modifier.align(Alignment.Center),
                    )
                ExecutorState.READY ->
                    OverlayCard(
                        title = "Gata de decolare",
                        message = "Confirmă decolarea pentru a începe zborul automat.",
                        buttonLabel = "Confirmă decolarea",
                        buttonTag = "confirm_takeoff",
                        onClick = onConfirmTakeoff,
                        modifier = Modifier.align(Alignment.Center),
                    )
                else -> Unit
            }
        }
        TelemetryStrip(state = state)
        ActionBar(
            state = state,
            onPauseToggle = onPauseToggle,
            onRth = onRth,
            onAbort = onAbort,
        )
    }
}

@Composable
private fun FlightTopBar(state: FlightUiState) {
    val (statusLabel, statusColor) =
        when (state.executorState) {
            ExecutorState.IDLE, ExecutorState.PREFLIGHT -> "PREGĂTIRE" to StatusBlue
            ExecutorState.READY -> "GATA DE DECOLARE" to StatusGreen
            ExecutorState.TAKEOFF -> "DECOLARE" to StatusBlue
            ExecutorState.CLIMB -> "URCARE" to StatusCyan
            ExecutorState.GOTO_POINT, ExecutorState.CAPTURE -> "ZBOR AUTOMAT" to StatusCyan
            ExecutorState.PAUSED -> "PAUZAT" to StatusAmber
            ExecutorState.RTH -> "RTH" to StatusAmber
            ExecutorState.LANDING -> "ATERIZARE" to StatusAmber
            ExecutorState.BATTERY_SWAP -> "SCHIMBĂ BATERIA" to StatusAmber
            ExecutorState.DONE -> "TERMINAT" to StatusGreen
            ExecutorState.ABORTED -> "ABORTAT" to StatusRed
        }
    val alert =
        state.alerts.lastOrNull { it.level == FlightAlertLevel.CRITICAL }
            ?: state.alerts.lastOrNull()
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(48.dp)
                .background(FlightBarBackground)
                .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(statusColor)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
        ) {
            Text(
                text = statusLabel,
                color = Color(0xFF061014),
                fontSize = 12.sp,
                fontWeight = FontWeight.Black,
                maxLines = 1,
            )
        }
        val progressText =
            "PUNCT ${state.currentPointOrdinal} / ${state.totalPoints} · " +
                "BAT ${state.currentBattery}/${state.totalBatteries}"
        Text(
            text = progressText,
            color = FlightText,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
        Box(modifier = Modifier.weight(1f)) {
            if (alert != null) {
                val alertColor =
                    when (alert.level) {
                        FlightAlertLevel.CRITICAL -> StatusRed
                        FlightAlertLevel.WARNING -> StatusAmber
                        FlightAlertLevel.INFO -> StatusBlue
                    }
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(alertColor.copy(alpha = 0.22f))
                            .border(1.dp, alertColor, RoundedCornerShape(6.dp))
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = if (alert.level == FlightAlertLevel.INFO) "i" else "!",
                        color = alertColor,
                        fontWeight = FontWeight.Black,
                        fontSize = 16.sp,
                    )
                    Text(
                        text = "${alert.title}: ${alert.message}",
                        color = Color.White,
                        fontSize = 13.sp,
                        lineHeight = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            } else {
                Text(
                    text = state.controllerMessage ?: if (state.controllerConnected) "Conectat" else "Neconectat",
                    color = if (state.controllerConnected) StatusGreen else FlightMuted,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Text(
            text = formatDuration(state.elapsedMs),
            color = FlightText,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

@Composable
private fun FpvPanel(
    state: FlightUiState,
    mission: MissionPlan,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier
                .clip(RoundedCornerShape(8.dp))
                .background(Color.Black)
                .border(1.dp, FlightBorder, RoundedCornerShape(8.dp)),
    ) {
        if (state.simulated) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "SIMULATOR",
                        color = StatusAmber,
                        fontWeight = FontWeight.Black,
                        fontSize = 20.sp,
                    )
                    Text(
                        "Fără flux video FPV pe simulatorul software",
                        color = FlightMuted,
                        fontSize = 13.sp,
                    )
                }
            }
        } else {
            FpvView(modifier = Modifier.fillMaxSize())
        }
        PanelToolbar(
            leftText = "FPV LIVE",
            buttonText = if (expanded) "Ambele" else "FPV mare",
            onToggleExpand = onToggleExpand,
            modifier = Modifier.align(Alignment.TopCenter),
        )
        Box(
            modifier =
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.65f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
        ) {
            Text(
                text = "FOTO ${state.completedPointIndices.size} / ${state.totalPoints}",
                color = FlightText,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        state.lastPhotoName?.let { name ->
            Box(
                modifier =
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.65f))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Text(
                    text = name,
                    color = FlightText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        if (mission.photoPoints.isEmpty()) {
            Text(
                text = "Misiune fără puncte foto",
                color = StatusAmber,
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
}

@Composable
private fun MapPanel(
    state: FlightUiState,
    mission: MissionPlan,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier
                .clip(RoundedCornerShape(8.dp))
                .background(FlightPanelBackground)
                .border(1.dp, FlightBorder, RoundedCornerShape(8.dp)),
    ) {
        FlightMapView(
            mission = mission,
            overlay =
                FlightMapOverlay(
                    telemetry = state.telemetry,
                    completedPointIndices = state.completedPointIndices,
                    missedPointIndices = state.missedPointIndices,
                ),
            modifier = Modifier.fillMaxSize(),
        )
        PanelToolbar(
            leftText = "HARTĂ",
            buttonText = if (expanded) "Ambele" else "Hartă mare",
            onToggleExpand = onToggleExpand,
            modifier = Modifier.align(Alignment.TopCenter),
        )
        Box(
            modifier =
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.7f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
        ) {
            Text(
                text = "● făcut   ● ratat   ● rămas   ● dronă   ● Home",
                color = FlightText,
                fontSize = 11.sp,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun PanelToolbar(
    leftText: String,
    buttonText: String,
    onToggleExpand: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Box(
            modifier =
                Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.65f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
        ) {
            Text(
                text = leftText,
                color = FlightText,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Button(
            onClick = onToggleExpand,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
            modifier = Modifier.height(34.dp),
            colors =
                ButtonDefaults.buttonColors(
                    containerColor = Color.Black.copy(alpha = 0.7f),
                    contentColor = FlightText,
                ),
        ) {
            Text(buttonText, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun TelemetryStrip(state: FlightUiState) {
    val telemetry = state.telemetry
    val horizontalSpeed = hypot(telemetry.velocityNorthMs, telemetry.velocityEastMs)
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(48.dp)
                .background(FlightBarBackground)
                .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val remainingMinutes = (telemetry.estimatedRemainingFlightTimeS / 60).coerceAtLeast(0)
        MetricCell(
            label = "BATERIE",
            value = "${telemetry.batteryPct.roundToInt()}% · $remainingMinutes min",
            valueColor = if (telemetry.batteryPct <= 30.0) StatusRed else FlightText,
        )
        MetricCell(
            label = "SATELIȚI",
            value = telemetry.gpsSatellites.toString(),
            valueColor = if (telemetry.gpsSatellites < 10) StatusAmber else FlightText,
        )
        MetricCell(
            label = "SEMNAL",
            value = "▂▄▆ ${telemetry.rcSignalPct}%",
            valueColor = if (telemetry.rcSignalPct <= 0) StatusRed else FlightText,
        )
        MetricCell(
            label = "ALT",
            value = String.format(Locale.US, "%.1f m", telemetry.altitudeRelativeM),
        )
        MetricCell(
            label = "VITEZĂ",
            value = String.format(Locale.US, "%.1f m/s", horizontalSpeed),
        )
        MetricCell(
            label = "HOME",
            value = String.format(Locale.US, "%.0f m", state.distanceToHomeM),
        )
    }
}

@Composable
private fun RowScope.MetricCell(
    label: String,
    value: String,
    valueColor: Color = FlightText,
) {
    Column(
        modifier = Modifier.weight(1f).padding(horizontal = 5.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = label,
            color = FlightMuted,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
        Text(
            text = value,
            color = valueColor,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ActionBar(
    state: FlightUiState,
    onPauseToggle: () -> Unit,
    onRth: () -> Unit,
    onAbort: () -> Unit,
) {
    val paused = state.executorState == ExecutorState.PAUSED
    val pauseEnabled = paused || state.executorState in PAUSABLE_STATES
    val rthEnabled = state.executorState in RTH_ALLOWED_STATES
    val abortEnabled = state.executorState != ExecutorState.DONE && state.executorState != ExecutorState.ABORTED
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(80.dp)
                .background(FlightBackground)
                .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Button(
            onClick = onPauseToggle,
            enabled = pauseEnabled,
            modifier =
                Modifier
                    .weight(0.85f)
                    .fillMaxHeight()
                    .testTag("flight_pause"),
            shape = RoundedCornerShape(12.dp),
            colors =
                ButtonDefaults.buttonColors(
                    containerColor = StatusAmber,
                    contentColor = Color(0xFF1A1000),
                    disabledContainerColor = Color(0xFF4E4638),
                    disabledContentColor = Color(0xFF9E9480),
                ),
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (paused) "▶" else "⏸", fontSize = 20.sp, fontWeight = FontWeight.Black)
                Text(
                    text = if (paused) "REIA" else "PAUZĂ",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Black,
                    maxLines = 1,
                )
            }
        }
        Button(
            onClick = onRth,
            enabled = rthEnabled,
            modifier =
                Modifier
                    .weight(0.85f)
                    .fillMaxHeight()
                    .testTag("flight_rth"),
            shape = RoundedCornerShape(12.dp),
            colors =
                ButtonDefaults.buttonColors(
                    containerColor = StatusBlue,
                    contentColor = Color(0xFF00131C),
                    disabledContainerColor = Color(0xFF30434D),
                    disabledContentColor = Color(0xFF81939C),
                ),
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("⌂", fontSize = 20.sp, fontWeight = FontWeight.Black)
                Text(
                    text = "RTH",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Black,
                    maxLines = 1,
                )
            }
        }
        AbortSlideButton(
            enabled = abortEnabled,
            onAbort = onAbort,
            modifier = Modifier.weight(2.2f).fillMaxHeight(),
        )
    }
}

@Composable
fun AbortSlideButton(
    enabled: Boolean,
    onAbort: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val handleWidthPx = with(density) { ABORT_HANDLE_WIDTH.toPx() }
    val horizontalPaddingPx = with(density) { ABORT_PADDING.toPx() }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var trackWidth by remember { mutableIntStateOf(0) }
    val maxOffset = (trackWidth - handleWidthPx - 2f * horizontalPaddingPx).coerceAtLeast(0f)
    val background = if (enabled) Color(0xFFB71C1C) else Color(0xFF4E3434)
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(background)
                .border(2.dp, if (enabled) Color(0xFFFF8A80) else Color(0xFF6D5A5A), RoundedCornerShape(12.dp))
                .onSizeChanged { trackWidth = it.width }
                .testTag("abort_slide")
                .pointerInput(enabled, maxOffset) {
                    if (!enabled) {
                        return@pointerInput
                    }
                    detectDragGestures(
                        onDragCancel = { dragOffset = 0f },
                        onDragEnd = {
                            if (maxOffset > 0f && dragOffset >= maxOffset * ABORT_THRESHOLD) {
                                dragOffset = 0f
                                onAbort()
                            } else {
                                dragOffset = 0f
                            }
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            dragOffset = (dragOffset + dragAmount.x).coerceIn(0f, maxOffset)
                        },
                    )
                },
    ) {
        Text(
            text = "GLISEAZĂ PENTRU ABORT  ⛔",
            color = if (enabled) Color.White else Color(0xFFB8A6A6),
            fontSize = 17.sp,
            fontWeight = FontWeight.Black,
            modifier = Modifier.align(Alignment.Center).padding(horizontal = 60.dp),
            maxLines = 1,
        )
        Box(
            modifier =
                Modifier
                    .offset { IntOffset(dragOffset.roundToInt(), 0) }
                    .padding(horizontal = ABORT_PADDING, vertical = ABORT_PADDING)
                    .size(ABORT_HANDLE_WIDTH, 56.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (enabled) Color(0xFF7F0000) else Color(0xFF3F2A2A))
                    .border(1.dp, Color(0xFFFFCDD2), RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "→",
                color = Color.White,
                fontSize = 26.sp,
                fontWeight = FontWeight.Black,
            )
        }
    }
}

@Composable
private fun OverlayCard(
    title: String,
    message: String,
    buttonLabel: String,
    buttonTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.width(360.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF2B2100)),
        shape = RoundedCornerShape(14.dp),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = title,
                color = StatusAmber,
                fontSize = 20.sp,
                fontWeight = FontWeight.Black,
            )
            Text(
                text = message,
                color = Color.White,
                fontSize = 14.sp,
                style = MaterialTheme.typography.bodyMedium,
            )
            Button(
                onClick = onClick,
                modifier = Modifier.fillMaxWidth().height(56.dp).testTag(buttonTag),
                colors = ButtonDefaults.buttonColors(containerColor = StatusAmber, contentColor = Color(0xFF1A1000)),
            ) {
                Text(buttonLabel, fontSize = 16.sp, fontWeight = FontWeight.Black)
            }
        }
    }
}

private fun formatDuration(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%02d:%02d", minutes, seconds)
}

private val PAUSABLE_STATES =
    setOf(
        ExecutorState.TAKEOFF,
        ExecutorState.CLIMB,
        ExecutorState.GOTO_POINT,
        ExecutorState.CAPTURE,
    )

private val RTH_ALLOWED_STATES =
    setOf(
        ExecutorState.TAKEOFF,
        ExecutorState.CLIMB,
        ExecutorState.GOTO_POINT,
        ExecutorState.CAPTURE,
        ExecutorState.PAUSED,
    )

private const val ABORT_THRESHOLD = 0.8f
private val ABORT_HANDLE_WIDTH = 64.dp
private val ABORT_PADDING = 4.dp
