package ro.agridrone.droneapp.settings

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SimulatorSettingsStore
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) {
        private val preferences =
            context.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)
        private val _enabled =
            MutableStateFlow(preferences.getBoolean(KEY_SIMULATED_DRONE, false))
        val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

        fun isEnabled(): Boolean = _enabled.value

        fun setEnabled(enabled: Boolean) {
            preferences.edit().putBoolean(KEY_SIMULATED_DRONE, enabled).apply()
            _enabled.value = enabled
        }

        private companion object {
            const val PREFS_FILE = "droneapp_debug_settings"
            const val KEY_SIMULATED_DRONE = "simulated_drone_enabled"
        }
    }
