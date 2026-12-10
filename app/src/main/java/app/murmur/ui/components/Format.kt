package app.murmur.ui.components

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Format {
    fun bytes(b: Long): String = when {
        b < 1024 -> "$b B"
        b < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", b / 1024.0)
        b < 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f MB", b / (1024.0 * 1024))
        else -> String.format(Locale.US, "%.2f GB", b / (1024.0 * 1024 * 1024))
    }

    private val clock = ThreadLocal.withInitial { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    private val clockSec = ThreadLocal.withInitial { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    /** Board time column: "14:07". */
    fun time(ms: Long): String = clock.get()!!.format(Date(ms))
    fun timeSec(ms: Long): String = clockSec.get()!!.format(Date(ms))

    fun duration(ms: Long): String {
        val s = ms / 1000
        return when {
            s < 60 -> "${s}s"
            s < 3600 -> "${s / 60}m ${s % 60}s"
            else -> "${s / 3600}h ${(s % 3600) / 60}m"
        }
    }

    /** Regional-indicator flag for an ISO country code; null-safe. */
    fun flag(cc: String?): String? {
        if (cc == null || cc.length != 2) return null
        val base = 0x1F1E6 - 'A'.code
        return String(Character.toChars(base + cc[0].uppercaseChar().code)) + String(Character.toChars(base + cc[1].uppercaseChar().code))
    }
}
