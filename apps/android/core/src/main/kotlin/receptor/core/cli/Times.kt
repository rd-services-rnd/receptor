package receptor.core.cli

import java.time.ZoneId

object Times {
    private val relativeTimePattern = Regex("^\\d+[smhd]$")

    fun isRelative(text: String): Boolean = relativeTimePattern.matches(text.trim().lowercase())

    fun duration(text: String): Long {
        val m = Regex("^(\\d+)([smhd]?)$").find(text.trim().lowercase()) ?: throw UsageException("'$text' isn't a duration like 30m, 2h or 7d")
        val unitMs = when (m.groupValues[2]) {
            "", "s" -> 1_000L
            "m" -> 60_000L
            "h" -> 3_600_000L
            else -> 86_400_000L
        }
        val n = m.groupValues[1].toLongOrNull()?.takeIf { it <= Long.MAX_VALUE / unitMs }
            ?: throw UsageException("Duration is too long")
        return n * unitMs
    }

    fun toShortText(elapsedMs: Long): String {
        val s = elapsedMs / 1000
        return when {
            s < 60 -> "${s}s"
            s < 3600 -> "${s / 60}m"
            s < 86_400 -> "${s / 3600}h ${s % 3600 / 60}m"
            else -> "${s / 86_400}d ${s % 86_400 / 3600}h"
        }
    }

    fun since(text: String, now: Long, zone: ZoneId, recordInputFailure: receptor.core.FailureRecorder): Long =
        SinceTime.parse(text, recordInputFailure = recordInputFailure).toInstant({ now }, { zone }).toEpochMilli()
}
