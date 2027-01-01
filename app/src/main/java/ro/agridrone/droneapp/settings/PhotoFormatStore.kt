package ro.agridrone.droneapp.settings

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import ro.agridrone.drone.dji.DjiPhotoFormat
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PhotoFormatStore
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) {
        private val preferences = context.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)

        fun format(): DjiPhotoFormat {
            val raw = preferences.getString(KEY_FORMAT, DjiPhotoFormat.JPEG.name) ?: DjiPhotoFormat.JPEG.name
            return runCatching { DjiPhotoFormat.valueOf(raw) }.getOrDefault(DjiPhotoFormat.JPEG)
        }

        fun setFormat(format: DjiPhotoFormat) {
            preferences.edit().putString(KEY_FORMAT, format.name).apply()
        }

        private companion object {
            const val PREFS_FILE = "droneapp_photo_settings"
            const val KEY_FORMAT = "photo_format"
        }
    }
