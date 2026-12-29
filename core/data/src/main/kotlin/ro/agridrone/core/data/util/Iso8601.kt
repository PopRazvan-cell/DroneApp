package ro.agridrone.core.data.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object Iso8601 {
    private const val PATTERN = "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'"

    fun format(epochMillis: Long): String {
        val formatter =
            SimpleDateFormat(PATTERN, Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
        return formatter.format(Date(epochMillis))
    }
}
