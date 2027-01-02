@file:Suppress("MagicNumber")

package ro.agridrone.droneapp.flight

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ro.agridrone.core.mission.BatterySplit
import ro.agridrone.core.mission.GeoPoint
import ro.agridrone.core.mission.GeoPolygon
import ro.agridrone.core.mission.MissionEstimates
import ro.agridrone.core.mission.MissionLeg
import ro.agridrone.core.mission.MissionLimits
import ro.agridrone.core.mission.MissionPlan
import ro.agridrone.core.mission.PhotoPoint
import ro.agridrone.core.mission.safety.PreflightCheck
import ro.agridrone.core.mission.safety.PreflightCheckId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class FlightUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun startButtonStaysDisabledWhileAnyChecklistPointIsRed() {
        val state =
            mutableStateOf(
                preflightState(
                    check = PreflightCheck(PreflightCheckId.GPS_SATELLITES, false, "GPS insuficient: 4 sateliți."),
                    canStart = false,
                ),
            )
        composeRule.setContent {
            MaterialTheme {
                PreflightScreenContent(
                    state = state.value,
                    onAreaClearChange = {},
                    onVlosChange = {},
                    onWindChange = {},
                    onRetryConnect = {},
                    onStartMission = {},
                    onBack = {},
                )
            }
        }
        composeRule.onNodeWithTag("preflight_start").assertIsNotEnabled()

        state.value =
            preflightState(
                check = PreflightCheck(PreflightCheckId.GPS_SATELLITES, true, "GPS: 12 sateliți."),
                canStart = true,
            )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("preflight_start").assertIsEnabled()
    }

    @Test
    fun abortRequiresSlideNotSimpleTap() {
        var aborted = false
        composeRule.setContent {
            MaterialTheme {
                Box(modifier = Modifier.size(600.dp, 100.dp)) {
                    AbortSlideButton(
                        enabled = true,
                        onAbort = { aborted = true },
                        modifier = Modifier.fillMaxWidth().height(64.dp),
                    )
                }
            }
        }
        composeRule.onNodeWithTag("abort_slide").performClick()
        composeRule.waitForIdle()
        assertFalse("Un simplu tap nu trebuie să declanșeze Abort", aborted)

        composeRule.onNodeWithTag("abort_slide").performTouchInput {
            swipe(
                start = Offset(left + 4f, centerY),
                end = Offset(right - 4f, centerY),
                durationMillis = 400L,
            )
        }
        composeRule.waitForIdle()
        assertTrue("Glisarea completă trebuie să declanșeze Abort", aborted)
    }

    private fun preflightState(
        check: PreflightCheck,
        canStart: Boolean,
    ): FlightUiState =
        FlightUiState(
            loading = false,
            mission = sampleMission(),
            stage = FlightStage.PREFLIGHT,
            simulated = true,
            controllerConnected = true,
            preflightChecks = listOf(check),
            canStartMission = canStart,
            totalPoints = 2,
            totalBatteries = 1,
        )

    private fun sampleMission(): MissionPlan {
        val points =
            listOf(
                PhotoPoint(0, 27.10, 44.55, 0),
                PhotoPoint(1, 27.1001, 44.5501, 0),
            )
        return MissionPlan(
            formatVersion = 1,
            missionId = "flight-ui-test",
            parcelId = "parcel",
            name = "Test flight UI",
            sha256 = "test",
            altitudeM = 30.0,
            speedMs = 4.0,
            gimbalPitchDeg = -90.0,
            captureMode = "hover",
            photoPoints = points,
            legs = listOf(MissionLeg(0, 0, 1)),
            batterySplits = listOf(BatterySplit(1, 0, 1)),
            geofence =
                GeoPolygon(
                    listOf(
                        listOf(
                            GeoPoint(27.099, 44.549),
                            GeoPoint(27.101, 44.549),
                            GeoPoint(27.101, 44.551),
                            GeoPoint(27.099, 44.551),
                            GeoPoint(27.099, 44.549),
                        ),
                    ),
                ),
            limits = MissionLimits(100.0, 500.0, 30.0),
            estimates = MissionEstimates(1.0, 2, 1),
        )
    }
}
