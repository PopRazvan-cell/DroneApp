package ro.agridrone.droneapp.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SecureSettingsStore
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) {
        private val preferences: SharedPreferences = createPreferences(context)

        init {
            val storedDefaultsVersion = preferences.getInt(KEY_DEFAULTS_VERSION, 0)
            if (storedDefaultsVersion < CURRENT_DEFAULTS_VERSION) {
                preferences
                    .edit()
                    .putString(KEY_BASE_URL, DEFAULT_BASE_URL)
                    .putString(KEY_DEV_TOKEN, DEFAULT_DEV_TOKEN)
                    .putInt(KEY_DEFAULTS_VERSION, CURRENT_DEFAULTS_VERSION)
                    .apply()
            }
        }

        fun baseUrl(): String =
            preferences
                .getString(KEY_BASE_URL, DEFAULT_BASE_URL)
                .orEmpty()
                .ifBlank { DEFAULT_BASE_URL }

        fun devToken(): String =
            preferences
                .getString(KEY_DEV_TOKEN, DEFAULT_DEV_TOKEN)
                .orEmpty()
                .ifBlank { DEFAULT_DEV_TOKEN }

        fun isConfigured(): Boolean = baseUrl().isNotBlank() && devToken().isNotBlank()

        fun save(
            baseUrl: String,
            devToken: String,
        ) {
            preferences
                .edit()
                .putString(KEY_BASE_URL, baseUrl.trim())
                .putString(KEY_DEV_TOKEN, devToken.trim())
                .apply()
        }

        private fun createPreferences(context: Context): SharedPreferences {
            val masterKey =
                MasterKey
                    .Builder(context)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build()
            return EncryptedSharedPreferences.create(
                context,
                PREFS_FILE,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        }

        companion object {
            const val DEFAULT_BASE_URL = "https://api.agridrone.binarysquad.club"
            const val DEFAULT_DEV_TOKEN = "dev-token"
            private const val PREFS_FILE = "droneapp_secure_settings"
            private const val KEY_BASE_URL = "api_base_url"
            private const val KEY_DEV_TOKEN = "dev_token"
            private const val KEY_DEFAULTS_VERSION = "defaults_version"
            private const val CURRENT_DEFAULTS_VERSION = 1
        }
    }
