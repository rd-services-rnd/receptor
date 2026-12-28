package receptor.core.cli.screen

import receptor.core.cli.UsageException

object ScreenDuration {
    fun parse(text: String?, defaultMs: Long): Long {
        val t = text?.trim()?.lowercase() ?: return defaultMs
        return when {
            t.endsWith("ms") -> t.removeSuffix("ms").toLongOrNull()
            t.endsWith("s") -> toNumber(t.removeSuffix("s"))?.times(1000)?.toLong()
            t.endsWith("m") -> toNumber(t.removeSuffix("m"))?.times(60_000)?.toLong()
            else -> toNumber(t)?.times(1000)?.toLong()
        }?.coerceIn(0, MAX_DURATION_MS) ?: throw UsageException("durations look like 5s, 500ms or 2m")
    }

    private fun toNumber(text: String): Double? = text.takeIf(DECIMAL::matches)?.toDouble()

    private val DECIMAL = Regex("""[+-]?(\d+\.?\d*|\.\d+)""")
    private const val MAX_DURATION_MS = 600_000L
}
