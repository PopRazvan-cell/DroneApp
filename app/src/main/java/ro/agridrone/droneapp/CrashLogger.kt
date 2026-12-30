package ro.agridrone.droneapp

import android.content.Context
import android.os.Process
import android.util.Log

object CrashLogger {
    private const val PREFS_FILE = "droneapp_crash_log"
    private const val KEY_LAST_CRASH = "last_crash"
    private const val KEY_ACTIVE_OPERATION = "active_operation"
    private const val KEY_ACTIVE_OPERATION_AT = "active_operation_at"

    @Volatile
    private var installed = false

    fun install(context: Context) {
        if (installed) {
            return
        }
        installed = true
        val appContext = context.applicationContext
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            val details =
                buildString {
                    append("Thread: ")
                    append(thread.name)
                    append('\n')
                    append(Log.getStackTraceString(error))
                }
            runCatching {
                appContext
                    .getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_LAST_CRASH, details)
                    .remove(KEY_ACTIVE_OPERATION)
                    .remove(KEY_ACTIVE_OPERATION_AT)
                    .commit()
            }
            if (previousHandler != null) {
                previousHandler.uncaughtException(thread, error)
            } else {
                Process.killProcess(Process.myPid())
            }
        }
    }

    fun recoverAbruptOperation(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)
        val operation = prefs.getString(KEY_ACTIVE_OPERATION, null) ?: return
        val timestamp = prefs.getLong(KEY_ACTIVE_OPERATION_AT, 0L)
        val message =
            "Aplicația s-a închis brusc în timpul operației „$operation” " +
                "(fără excepție Java; posibil crash nativ). Timestamp: $timestamp\n"
        prefs
            .edit()
            .putString(KEY_LAST_CRASH, message)
            .remove(KEY_ACTIVE_OPERATION)
            .remove(KEY_ACTIVE_OPERATION_AT)
            .commit()
    }

    fun beginOperation(
        context: Context,
        name: String,
    ) {
        context.applicationContext
            .getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ACTIVE_OPERATION, name)
            .putLong(KEY_ACTIVE_OPERATION_AT, System.currentTimeMillis())
            .commit()
    }

    fun endOperation(context: Context) {
        context.applicationContext
            .getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_ACTIVE_OPERATION)
            .remove(KEY_ACTIVE_OPERATION_AT)
            .commit()
    }

    fun lastCrash(context: Context): String? =
        context.applicationContext
            .getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)
            .getString(KEY_LAST_CRASH, null)

    fun clear(context: Context) {
        context.applicationContext
            .getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_LAST_CRASH)
            .commit()
    }
}
