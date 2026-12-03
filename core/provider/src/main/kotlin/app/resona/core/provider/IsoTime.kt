package app.resona.core.provider

import java.util.Calendar
import java.util.TimeZone

private val ISO_INSTANT = Regex(
    """(\d{4})-(\d{2})-(\d{2})[T ](\d{2}):(\d{2})(?::(\d{2})(?:\.(\d+))?)?(Z|[+-]\d{2}:?\d{2})?""",
)

/**
 * Parses the ISO-8601 timestamps servers send ("2024-05-01T12:34:56.1234567Z", "...+05:30") to
 * UTC epoch ms, or null when unparseable. Hand-rolled because java.time needs API 26 and the app
 * supports 23; a missing zone is read as UTC.
 */
fun parseIsoInstant(text: String): Long? {
    val m = ISO_INSTANT.matchEntire(text.trim()) ?: return null
    val g = m.groupValues
    val calendar = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        clear()
        set(g[1].toInt(), g[2].toInt() - 1, g[3].toInt(), g[4].toInt(), g[5].toInt(), g[6].ifEmpty { "0" }.toInt())
    }
    val millis = g[7].takeIf { it.isNotEmpty() }?.padEnd(3, '0')?.take(3)?.toInt() ?: 0
    val offsetMs = when (val zone = g[8]) {
        "", "Z" -> 0L
        else -> {
            val digits = zone.substring(1).replace(":", "")
            val minutes = digits.take(2).toInt() * 60 + digits.drop(2).toInt()
            (if (zone[0] == '-') -1 else 1) * minutes * 60_000L
        }
    }
    return calendar.timeInMillis + millis - offsetMs
}
