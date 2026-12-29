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

        fun baseUrl(): String = preferences.getString(KEY_BASE_URL, "").orEmpty()

        fun devToken(): String = preferences.getString(KEY_DEV_TOKEN, "").orEmpty()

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

        private companion object {
            const val PREFS_FILE = "droneapp_secure_settings"
            const val KEY_BASE_URL = "api_base_url"
            const val KEY_DEV_TOKEN = "dev_token"
        }
    }
