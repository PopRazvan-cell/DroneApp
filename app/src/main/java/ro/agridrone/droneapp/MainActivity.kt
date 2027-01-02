package ro.agridrone.droneapp

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import dagger.hilt.android.AndroidEntryPoint
import ro.agridrone.drone.dji.DjiUsbLink
import ro.agridrone.droneapp.diag.DjiDiagnosticScreen
import ro.agridrone.droneapp.flight.FlightFlowScreen
import ro.agridrone.droneapp.settings.SettingsScreen
import ro.agridrone.droneapp.ui.MissionDetailScreen
import ro.agridrone.droneapp.ui.MissionsScreen

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val locationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestLocationPermissionIfNeeded()
        setContent {
            MaterialTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    DroneAppNavHost()
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        DjiUsbLink.onNewIntent(this, intent)
    }

    private fun requestLocationPermissionIfNeeded() {
        val fineGranted =
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        if (fineGranted) {
            return
        }
        locationPermissionLauncher.launch(
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
            ),
        )
    }
}

@Composable
private fun DroneAppNavHost() {
    val navController = rememberNavController()
    NavHost(
        navController = navController,
        startDestination = "missions",
    ) {
        composable("missions") {
            MissionsScreen(
                onOpenSettings = { navController.navigate("settings") },
                onOpenMission = { missionId -> navController.navigate("mission/$missionId") },
            )
        }
        composable("settings") {
            SettingsScreen(
                onBack = { navController.popBackStack() },
                onOpenDiagnostics =
                    if (BuildConfig.DEBUG) {
                        { navController.navigate("diagnostics") }
                    } else {
                        null
                    },
            )
        }
        if (BuildConfig.DEBUG) {
            composable("diagnostics") {
                DjiDiagnosticScreen(
                    onBack = { navController.popBackStack() },
                )
            }
        }
        composable(
            route = "mission/{missionId}",
            arguments = listOf(navArgument("missionId") { type = NavType.StringType }),
        ) { backStackEntry ->
            val missionId = backStackEntry.arguments?.getString("missionId").orEmpty()
            MissionDetailScreen(
                onBack = { navController.popBackStack() },
                onStartFlight = { navController.navigate("flight/$missionId") },
            )
        }
        composable(
            route = "flight/{missionId}",
            arguments = listOf(navArgument("missionId") { type = NavType.StringType }),
        ) {
            FlightFlowScreen(
                onExit = { navController.popBackStack() },
            )
        }
    }
}
