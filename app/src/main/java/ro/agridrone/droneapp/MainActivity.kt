package ro.agridrone.droneapp

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import dagger.hilt.android.AndroidEntryPoint
import ro.agridrone.drone.dji.DjiUsbLink
import ro.agridrone.droneapp.diag.DjiDiagnosticScreen
import ro.agridrone.droneapp.settings.SettingsScreen
import ro.agridrone.droneapp.ui.MissionDetailScreen
import ro.agridrone.droneapp.ui.MissionsScreen

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
        ) {
            MissionDetailScreen(
                onBack = { navController.popBackStack() },
            )
        }
    }
}
